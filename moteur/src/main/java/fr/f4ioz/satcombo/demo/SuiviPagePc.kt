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
 * SatMe-PC's page, the Suivi tab's additions: the list of passes kept short
 * (the next « 6 h / 12 h / 24 h », one line per satellite on demand), the
 * light of each pass (sun, eclipse, both), the passes worth a mark (a square
 * or a country the log lacks, from the skeds announced), « prêt pour le
 * passage » — a read-only card that tells what is ready and what is missing —
 * and the preview of one pass of the lists (its sky path and its figures,
 * in the frame of the sky, to tell whether it is worth it).
 *
 * Nothing here starts anything: the card reads `GET /api/passage/pret`, the
 * preview `GET /api/passage/apercu`; neither follows, tunes or moves anything.
 *
 * Kept apart from [PagePc] and inserted in it. Plain constants: no Kotlin
 * template in here, and the JS uses no template literals.
 */
object SuiviPagePc {

    /** The list's span, next to the filter. */
    const val DUREE = """<span class="bascule-c suv-duree" id="suv-duree" role="group" aria-label="Durée de la liste des passages" onclick="event.stopPropagation()"><button type="button" data-h="6" onclick="suvDuree(6)" title="Les passages qui commencent dans les 6 heures">6 h</button><button type="button" data-h="12" onclick="suvDuree(12)" title="Les passages qui commencent dans les 12 heures">12 h</button><button type="button" data-h="24" onclick="suvDuree(24)" title="Les passages qui commencent dans les 24 heures">24 h</button></span>"""

    /** One line per satellite: its next pass, the later ones behind « +n ». */
    const val GROUPE = """<label class="petit" title="Une ligne par satellite : son prochain passage ; « +n » montre ses passages suivants"><input type="checkbox" id="suv-groupe" onchange="suvGroupe(this.checked)"> un par satellite</label>"""

    /** « Prêt pour le passage »: filled by suvPret(), hidden while no satellite is followed. */
    const val PRET = """<details class="suv-pret" id="suv-pret" hidden><summary title="Ce qui est prêt pour le passage du satellite suivi, et ce qui manque (en rouge). Lecture seule : rien n'est lancé d'ici. Un clic : le détail"><b id="suv-pret-r"></b><span id="suv-pret-p"></span></summary><div id="suv-pret-d"></div></details>"""

    /** The preview of one pass, over the sky of the satellite followed (inside `.ecran`): filled by apcRend(). */
    const val APERCU = """<div id="apc" hidden role="region" aria-label="Aperçu d'un passage">
          <div class="apc-tete"><b id="apc-titre"></b><span class="apc-nav"><button type="button" onclick="apcPas(-1)" title="Le passage d'avant dans la liste (flèche haut)" aria-label="Passage précédent">▲</button><button type="button" onclick="apcPas(1)" title="Le passage d'après dans la liste (flèche bas)" aria-label="Passage suivant">▼</button><button type="button" id="apc-retour" onclick="apcFerme()" title="Revenir au passage suivi : fermer l'aperçu et revoir le ciel en direct (Échap). L'aperçu se ferme de lui-même quand un passage suivi commence. Lecture seule : rien n'est suivi, accordé ni tourné">↩ Passage suivi</button></span></div>
          <div class="apc-corps"><svg id="apc-ciel" viewBox="-112 -114 224 228" preserveAspectRatio="xMidYMid meet" role="img" aria-label="Le tracé du passage dans le ciel"></svg><div id="apc-infos"></div></div>
        </div>"""

    const val STYLE = """
  /* Suivi (SuiviPagePc): the list's span and grouping, the light and worth-it marks. */
  .suv-duree { flex:none; }
  .suv-duree button { white-space:nowrap; }
  #v-station #filtre { flex:1 1 90px; min-width:90px; }
  tr.suv-reste > td { padding:8px 4px; }
  .suv-lum { font-size:12px; cursor:help; }
  .suv-SOLEIL { color:var(--ambre); } .suv-PARTIEL, .suv-ECLIPSE { color:var(--texte-2); }
  .suv-reco { cursor:help; font-size:11px; padding:0 6px; }
  .suv-plus { padding:0 7px; font-size:11px; line-height:17px; border-radius:20px; }
  tr.suv-suite > td { color:var(--texte-2); }
  tr.suv-suite > td:nth-child(5) { padding-left:16px; }
  /* « Prêt pour le passage »: one line, the detail on demand. */
  .suv-pret { margin-top:6px; flex:none; }
  .suv-pret > summary { display:flex; flex-wrap:wrap; align-items:center; gap:4px 8px; cursor:pointer; list-style:none; font-size:var(--fs-s); }
  .suv-pret > summary::-webkit-details-marker { display:none; }
  #suv-pret-r.suv-ok { color:var(--vert); } #suv-pret-r.suv-manque { color:var(--rouge, #ff6b6b); }
  #suv-pret-p { display:flex; flex-wrap:wrap; gap:4px; }
  #suv-pret-p .pastille { font-size:11px; padding:0 7px; }
  #suv-pret-d { margin-top:4px; font-size:var(--fs-s); }
  .suv-pret-l b { display:inline-block; min-width:128px; }
  .suv-e-MANQUE, .suv-e-MANQUE b { color:var(--rouge, #ff6b6b); } .suv-e-PRET b { color:var(--vert); } .suv-e-SANS { color:var(--texte-2); }
  /* The satellite's name and its countdown: closer together on one line, on two rather than cut when the name is long. */
  #v-station .suv-nom { flex-wrap:wrap; gap:2px 8px; }
  #v-station .suv-nom #compte { margin-left:auto; }
  /* The preview of one pass: over the sky, in its frame; the row looked at marked in the lists. */
  #apc { position:absolute; inset:0; z-index:3; display:flex; flex-direction:column; background:var(--creux); border:1px solid var(--ambre); border-radius:var(--r2); }
  #apc[hidden] { display:none; }
  .apc-tete { flex:none; display:flex; flex-wrap:wrap; align-items:center; gap:4px 8px; padding:4px 8px; font-size:var(--fs-s); background:color-mix(in srgb, var(--ambre) 16%, transparent); }
  .apc-tete b { flex:1 1 auto; color:var(--ambre); }
  .apc-nav { display:flex; gap:4px; margin-left:auto; }
  .apc-nav button { padding:2px 8px; font-size:12px; white-space:nowrap; }
  .apc-corps { flex:1; min-height:0; display:flex; gap:8px; padding:4px 8px 6px; }
  #apc #apc-ciel { position:static; flex:1 1 54%; min-width:0; width:auto; height:100%; }
  #apc-infos { flex:1 1 46%; min-width:0; overflow:auto; font-size:var(--fs-s); line-height:1.4; }
  /* While a pass is looked at, the lines about the followed pass under the sky leave it their room. */
  .ecran.apc-on ~ #infos-passage, .ecran.apc-on ~ #ciel-plan, .ecran.apc-on ~ #suv-pret { display:none; }
  .apc-app { margin-bottom:4px; }
  .apc-i { display:flex; gap:6px; }
  .apc-i > b { flex:none; width:64px; font-weight:normal; color:var(--texte-2); }
  .apc-i > span { min-width:0; } .apc-i > span > b { color:var(--ambre); }
  .apc-act { display:flex; flex-wrap:wrap; align-items:center; gap:4px 8px; margin-top:6px; }
  .apc-act button { padding:2px 8px; font-size:12px; }
  tr.apc-l, td.apc-r { cursor:pointer; }
  td.apc-r:hover svg { outline:1px solid var(--ambre); border-radius:50%; }
  tr.apc-l:focus-visible { outline:1px solid var(--cyan); outline-offset:-1px; }
  tr.apc-choisi > td { background:color-mix(in srgb, var(--ambre) 18%, transparent); }
  tr.apc-choisi > td:first-child { box-shadow:inset 3px 0 0 var(--ambre); }
  /* Narrow screens: the frame grows with the preview, the sky above its figures. */
  @media (max-width:700px) {
    #v-station .ecran.apc-on { height:auto; }
    .apc-on #apc { position:relative; inset:auto; }
    .apc-corps { flex-direction:column; }
    #apc #apc-ciel { flex:none; width:100%; height:auto; max-height:300px; aspect-ratio:1; }
    #apc-infos { flex:none; overflow:visible; }
  }
  /* The followed satellite's passes of the next 3 days, a title row for each day. */
  #suivants tr.suv-jour > td { position:sticky; top:0; z-index:1; background:var(--creux); color:var(--cyan); font-size:var(--fs-s); padding:3px 4px; border-bottom:1px solid var(--bord, #2a3a4a); }
  #suivants tr.suv-jour > td .petit { color:var(--texte-2); }
  /* Room for « prêt pour le passage » without a scrollbar on the column. */
  @media (min-width:1101px) and (min-height:600px) { #v-station #suivants-boite { max-height:20vh; } }
"""

    const val SCRIPT = """
// ------------------------------------------------------------------ Suivi: the list's span and grouping, light, worth-it marks, « prêt pour le passage » (SuiviPagePc)
// A var: dessinePassages() may run before this line does.
var SUV = { heures: 6, groupe: false, max: 30, tout: false, ouverts: new Set(), pretVu: null };
function suvLit(k, d) { try { const v = localStorage.getItem('satme.suivi.' + k); return v == null ? d : v; } catch (x) { return d; } }
function suvGarde(k, v) { try { localStorage.setItem('satme.suivi.' + k, v); } catch (x) {} }
SUV.heures = [6, 12, 24].indexOf(+suvLit('heures', 6)) >= 0 ? +suvLit('heures', 6) : 6;
SUV.groupe = suvLit('groupe', '0') === '1';
function suvMarque() {
  document.querySelectorAll('#suv-duree button').forEach(b => { const a = +b.dataset.h === SUV.heures; b.classList.toggle('actif', a); b.setAttribute('aria-pressed', String(a)); });
  const c = g('suv-groupe'); if (c) c.checked = SUV.groupe;
}
function suvDuree(h) { SUV.heures = h; SUV.tout = false; suvGarde('heures', h); suvMarque(); dessinePassages(); }
function suvGroupe(on) { SUV.groupe = !!on; SUV.tout = false; suvGarde('groupe', on ? '1' : '0'); SUV.ouverts.clear(); dessinePassages(); }
function suvTout() { SUV.tout = true; dessinePassages(); }
/** The list's last row: what is left out, and the button that shows it. */
function suvHtmlReste(n) {
  if (n <= 0) return '';
  const quoi = n + (SUV.groupe ? (n > 1 ? ' autres satellites' : ' autre satellite') : (n > 1 ? ' autres passages' : ' autre passage')) + ' dans les ' + SUV.heures + ' h';
  return '<tr class="suv-reste"><td colspan="8">' + (SUV.tout ? '<span class="petit">… et ' + quoi + ' : filtre la liste' + (SUV.groupe ? '' : ', ou coche « un par satellite »') + '.</span>'
    : '<button type="button" onclick="suvTout()" title="La liste ne montre d’abord que les ' + SUV.max + ' premières lignes">Montrer la suite</button> <span class="petit">' + quoi + '</span>') + '</td></tr>';
}
function suvPlus(n, ev) { ev.stopPropagation(); if (SUV.ouverts.has(n)) SUV.ouverts.delete(n); else SUV.ouverts.add(n); dessinePassages(); }
/** The rows to draw: every pass in time order, or the next pass of each satellite with its later ones behind « +n ». */
function suvRangees(ps) {
  if (!SUV.groupe) return ps.map(p => ({ p: p, autres: [], suite: false }));
  const par = new Map();
  ps.forEach(p => { const e = par.get(p.catnum); if (e) e.autres.push(p); else par.set(p.catnum, { p: p, autres: [], suite: false }); });
  const l = [];
  par.forEach(e => { l.push(e); if (SUV.ouverts.has(e.p.catnum)) e.autres.forEach(a => l.push({ p: a, autres: [], suite: true })); });
  return l;
}
function suvHtmlPlus(r) {
  if (!r.autres.length) return '';
  const o = SUV.ouverts.has(r.p.catnum), n = r.autres.length;
  return ' <button type="button" class="suv-plus" aria-expanded="' + o + '" title="' + n + (n > 1 ? ' autres passages' : ' autre passage') + ' dans les ' + SUV.heures + ' h : ' +
    r.autres.map(a => hm(a.aos)).join(', ') + '. Un clic : ' + (o ? 'les cacher' : 'les montrer') + '" onclick="suvPlus(' + r.p.catnum + ', event)">' + (o ? '−' : '+') + n + '</button>';
}
const SUV_LUM = { SOLEIL: ['☀', 'au soleil pendant tout le passage'], PARTIEL: ['◐', 'au soleil une partie du passage, dans l’ombre de la Terre le reste'],
  ECLIPSE: ['●', 'en éclipse (dans l’ombre de la Terre) pendant tout le passage : certains satellites coupent alors leur émetteur'] };
function suvHtmlLum(p) { const l = SUV_LUM[p.lum]; return l ? ' <span class="suv-lum suv-' + p.lum + '" title="Satellite ' + l[1] + '">' + l[0] + '</span>' : ''; }
function suvHtmlReco(p) {
  return p.reco && p.reco.length ? ' <span class="pastille ok suv-reco" title="À ne pas manquer, d’après les skeds annoncés et ton carnet : ' +
    String(p.reco.join(' · ')).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;') + '">nouveau</span>' : '';
}
/** The list's calendar file: the same filters and the same span as the list. */
function suvIcs(seulFav, seulActifs) {
  return 'api/passages.ics?f=' + enc(g('filtre').value.trim()) + (seulFav ? '&fav=1' : '') + (seulActifs ? '&actifs=1' : '') + '&heures=' + SUV.heures;
}
// « Prêt pour le passage »: read only (GET), redrawn only when something changed so the detail stays open.
async function suvPret() {
  const b = g('suv-pret');
  if (!b || window.SATME_TELEPHONE || document.hidden || g('v-station').hidden) return;
  let j = null;
  try { j = await (await fetch('api/passage/pret')).json(); } catch (x) {}
  const vu = JSON.stringify(j && j.ok ? [j.satellite, j.lignes] : null);
  if (vu === SUV.pretVu) return;
  SUV.pretVu = vu;
  if (!j || !j.ok || !j.satellite) { b.hidden = true; return; }
  const cl = { PRET: 'ok', MANQUE: 'danger', SANS: '' }, sg = { PRET: '✓', MANQUE: '✕', SANS: '–' };
  const e = x => String(x == null ? '' : x).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
  const r = g('suv-pret-r');
  r.textContent = j.manque ? j.resume : 'Prêt pour le passage';
  r.className = j.manque ? 'suv-manque' : 'suv-ok';
  g('suv-pret-p').innerHTML = j.lignes.map(l => '<span class="pastille ' + cl[l.etat] + '" title="' + e(l.nom + ' : ' + l.texte) + '">' + sg[l.etat] + ' ' + e(l.nom) + '</span>').join('');
  g('suv-pret-d').innerHTML = j.lignes.map(l => '<div class="suv-pret-l suv-e-' + l.etat + '"><b>' + sg[l.etat] + ' ' + e(l.nom) + '</b> ' + e(l.texte) + '</div>').join('') +
    '<div class="petit">Cette fiche ne lance rien. « ⚡ Préparer le passage » prend la source, lance les décodeurs et prévoit l’enregistrement (réception seulement).</div>';
  b.hidden = false;
}
// ------------------------------------------------------------------ Suivi: the followed satellite's passes of the next 3 days, by day (GET api/suivi/passages, read only)
var SUV3 = { cat: 0, jours: null, liste: [], t: 0, enCours: false };
/** The day's title: « aujourd’hui », « demain », then the weekday and the date. */
function suvTitreJour(i, ms) {
  const d = new Date(ms), u = utc();
  const date = u ? d.toISOString().slice(5, 10).split('-').reverse().join('/') : d.toLocaleDateString(undefined, { day: '2-digit', month: '2-digit' });
  const sem = d.toLocaleDateString(undefined, { weekday: 'long', timeZone: u ? 'UTC' : undefined });
  return i === 0 ? 'Aujourd’hui · ' + date : i === 1 ? 'Demain · ' + date : sem + ' ' + date;
}
function suvLigneSuivants(p) {
  return '<tr class="apc-l" tabindex="0" data-apc="' + apcCle(p) + '" title="Aperçu de ce passage : son tracé dans le ciel et ses chiffres, sans rien suivre ni accorder (flèches haut et bas : le passage d’avant, d’après)" onclick="apcOuvre(' + p.catnum + ',' + p.aos + ',\'suivants\',event)">' + celluleAgenda(p) + '<td class="rosace">' + rosace(p.trace, p.elMax, 40) + '</td><td>' + hm(p.aos) + '–' + hm(p.los) + marqueHorizon(p) + suvHtmlLum(p) + apMarque(p.catnum, p.aos, p.los) + '</td><td>' + Math.round(p.elMax) + '°</td><td>' +
    duree(p.los - p.aos) + '</td><td class="petit">' + Math.round(p.azAos) + '° → ' + Math.round(p.azLos) + '°</td></tr>';
}
function suvDessineSuivants() {
  const b = g('suivants'); if (!b) return;
  if (!SUV3.jours || !E || !E.suivi || SUV3.cat !== E.suivi.catnum) {   // not yet here: the 8 of the state, as before
    b.innerHTML = ((E && E.passagesSuivi) || []).map(p => '<tr class="apc-l" tabindex="0" data-apc="' + apcCle(p) + '" onclick="apcOuvre(' + p.catnum + ',' + p.aos + ',\'suivants\',event)">' + celluleAgenda(p) + '<td class="rosace">' + rosace(p.trace, p.elMax, 40) + '</td><td>' + jourHeure(p.aos) + marqueHorizon(p) + apMarque(p.catnum, p.aos, p.los) + '</td><td>' + Math.round(p.elMax) + '°</td><td>' + duree(p.los - p.aos) + '</td><td class="petit">' + Math.round(p.azAos) + '° → ' + Math.round(p.azLos) + '°</td></tr>').join('');
    apcMarque(); return;
  }
  const n = SUV3.t;
  b.innerHTML = SUV3.jours.map(j => '<tr class="suv-jour"><td colspan="6">' + suvTitreJour(j.jour, j.passages[0].aos) + ' <span class="petit">· ' + j.passages.length + (j.passages.length > 1 ? ' passages' : ' passage') + '</span></td></tr>' +
    j.passages.map(suvLigneSuivants).join('')).join('') || '<tr><td class="petit">Aucun passage dans les 3 prochains jours.</td></tr>';
  apcMarque();
}
/** Fetched when the satellite changes or its first passes move on, every 5 minutes otherwise (not with the state, polled every second). */
async function suv3Charge(force) {
  if (!E || !E.suivi || SUV3.enCours || (!force && SUV3.vide && Date.now() - SUV3.vide < 2000)) return;
  const cat = E.suivi.catnum;
  if (!force && SUV3.cat === cat && SUV3.jours && Date.now() - SUV3.t0 < 300000 && !(SUV3.liste[0] && SUV3.liste[0].los < Date.now())) return;
  SUV3.enCours = true;
  try {
    const j = await (await fetch('api/suivi/passages?decalage=' + (utc() ? 0 : -new Date().getTimezoneOffset()))).json();
    // An empty answer just after the satellite changed: the server has not worked its 72 h out yet. Asked again in 2 s, not in 5 minutes.
    if (j.ok && !j.jours.length) { SUV3.vide = Date.now(); }
    else if (j.ok && E && E.suivi && E.suivi.catnum === j.catnum) {
      SUV3.cat = j.catnum; SUV3.jours = j.jours; SUV3.t = j.maintenant; SUV3.t0 = Date.now();
      SUV3.liste = j.jours.flatMap(x => x.passages);
      g('suivants').dataset.vu = ''; suvDessineSuivants(); g('suivants').dataset.vu = SUV3.sig = JSON.stringify(SUV3.liste.map(p => [p.aos, p.agenda]));
    }
  } catch (x) {}
  SUV3.enCours = false;
}
// ------------------------------------------------------------------ Suivi: one pass of the lists looked at before it happens (read only: GET api/passage/apercu)
// A var: dessinePassages() and dessine() may run before this line does.
var APC = { cle: null, catnum: 0, aos: 0, src: '', j: null, rangs: [], suiviEnCours: false, n: 0 };
function apcCle(p) { return p.catnum + ':' + p.aos; }
/** The passes the arrows walk through: the list the preview was opened from, in the order shown. */
function apcListe() { return APC.src === 'suivants' ? ((SUV3.liste.length ? SUV3.liste : (E && E.passagesSuivi)) || []) : (APC.rangs || []); }
function apcMarque() {
  // The lists are worked out again now and then: the pass looked at is found again by its satellite and its hour.
  if (APC.cle) {
    const l = apcListe();
    if (!l.some(p => apcCle(p) === APC.cle)) { const q = l.find(p => p.catnum === APC.catnum && Math.abs(p.aos - APC.aos) < 120000); if (q) { APC.aos = q.aos; APC.cle = apcCle(q); } }
  }
  document.querySelectorAll('tr[data-apc]').forEach(r => r.classList.toggle('apc-choisi', !!APC.cle && r.dataset.apc === APC.cle));
}
/** A click on a pass: its preview; on the pass already looked at: back to the live sky. */
function apcOuvre(catnum, aos, src, ev) {
  if (ev) ev.stopPropagation();
  if (APC.cle === catnum + ':' + aos) { apcFerme(); return; }
  APC.cle = catnum + ':' + aos; APC.catnum = catnum; APC.aos = aos; APC.src = src;
  const pa = E && E.passage, t = Date.now();
  APC.suiviEnCours = !!(pa && t >= pa.aos && t <= pa.los);
  apcMarque();
  apcCharge();
}
async function apcCharge() {
  const n = ++APC.n;
  let j = null;
  try { j = await (await fetch('api/passage/apercu?catnum=' + APC.catnum + '&aos=' + APC.aos)).json(); } catch (x) {}
  // Another pass was asked meanwhile, or the preview was closed.
  if (n !== APC.n || !APC.cle) return;
  if (!j || !j.ok) { apcFerme(); if (typeof msgAvertit === 'function') msgAvertit('Aperçu : ' + ((j && j.erreur) || 'passage introuvable')); return; }
  APC.j = j; apcRend();
}
function apcFerme(pourquoi) {
  APC.n++; APC.cle = null; APC.j = null;
  const b = g('apc'); if (b) { b.hidden = true; g('s-ecran').classList.remove('apc-on'); }
  apcMarque();
  if (pourquoi && typeof annonce === 'function') annonce(pourquoi);
}
/** The pass before (-1) or after (+1) in the list, to compare quickly. */
function apcPas(d) {
  const l = apcListe(); if (!APC.cle || !l.length) return;
  let i = l.findIndex(p => apcCle(p) === APC.cle);
  i = i < 0 ? 0 : Math.max(0, Math.min(l.length - 1, i + d));
  if (apcCle(l[i]) === APC.cle) return;
  apcOuvre(l[i].catnum, l[i].aos, APC.src);
  const r = document.querySelector((APC.src === 'suivants' ? '#suivants' : '#passages') + ' tr.apc-choisi');
  if (r && r.scrollIntoView) r.scrollIntoView({ block: 'nearest' });
}
function apcCap(az) { return ['N', 'NE', 'E', 'SE', 'S', 'SO', 'O', 'NO'][Math.round((((az % 360) + 360) % 360) / 45) % 8]; }
/** « aujourd’hui », « demain », else the date, in the page's time (local or UTC). */
function apcJour(ms) {
  const j = t => { const d = new Date(t); return utc() ? Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()) : new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime(); };
  const n = Math.round((j(ms) - j(Date.now())) / 86400000);
  return n === 0 ? 'aujourd’hui' : n === 1 ? 'demain' : n === 2 ? 'après-demain' : 'le ' + jourHeure(ms).split(' ')[0];
}
/** Where the satellite is ([az, el]) at t, between two points of the path [t, az, el, lit]. */
function apcA(tr, t) {
  let i = 1; while (i < tr.length - 1 && tr[i][0] < t) i++;
  const a = tr[i - 1], b = tr[i], k = b[0] === a[0] ? 0 : Math.max(0, Math.min(1, (t - a[0]) / (b[0] - a[0])));
  let d = b[1] - a[1]; if (d > 180) d -= 360; if (d < -180) d += 360;
  return [a[1] + d * k, a[2] + (b[2] - a[2]) * k];
}
/** The pass on the sky, with the grid and the hidden zones of the live sky: path, AOS, LOS, culmination, way, minutes, Sun. */
function apcSvg(j) {
  const tr = j.trace, f = q => q[0].toFixed(1) + ',' + q[1].toFixed(1), XY = t => { const a = apcA(tr, t); return polaire(a[0], a[1]); };
  let s = grilleCiel();
  for (const [el, y] of [[30, -68.5], [60, -35.2]]) s += '<text x="2" y="' + y + '" fill="#6B7C8F" font-size="6">' + el + '°</text>';
  if (j.horizon) { const w = 360 / j.horizon.length; j.horizon.forEach((el, i) => { if (el > 0) s += zoneSvg([i * w, (i + 1) * w, Math.min(90, el)]); }); }
  const rg = E && E.rotor && E.rotor.reglages;
  if (rg && rg.zones) for (const z of litZones(rg.zones)) s += zoneSvg(z);
  if (!tr || tr.length < 2) return s;
  // The path: cyan in the sun, dashed grey in the Earth's shadow, faint where the horizon mask hides it.
  let run = [], cle = '';
  const vide = () => {
    if (run.length > 1) s += '<polyline fill="none" stroke="' + (cle[1] === '1' ? '#3FE0C8' : '#9AA7B4') + '" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"' +
      (cle[1] === '1' ? '' : ' stroke-dasharray="5 3"') + (cle[0] === '1' ? '' : ' stroke-opacity=".35"') + ' points="' + run.map(f).join(' ') + '"/>';
  };
  tr.forEach(p => {
    const k = (p[0] >= j.aos && p[0] <= j.los ? '1' : '0') + (p[3] ? '1' : '0'), q = polaire(p[1], p[2]);
    if (k !== cle) { run.push(q); vide(); run = [q]; cle = k; } else run.push(q);
  });
  vide();
  // The way it goes: two arrow heads, away from the culmination.
  const dur = j.los - j.aos;
  for (const part of [0.27, 0.73]) {
    const t = j.aos + dur * part, A = XY(t - dur * 0.01), B = XY(t + dur * 0.01), ang = Math.atan2(B[1] - A[1], B[0] - A[0]);
    const pt = (a, d) => (B[0] + d * Math.cos(a)).toFixed(1) + ',' + (B[1] + d * Math.sin(a)).toFixed(1);
    s += '<polygon points="' + pt(ang, 5) + ' ' + pt(ang + 2.5, 4.5) + ' ' + pt(ang - 2.5, 4.5) + '" fill="#3FE0C8" stroke="#0D151C" stroke-width=".6"/>';
  }
  // Where the words « AOS » and « LOS » go: inside the sky, on the line to the zenith.
  const mot = t => { const q = XY(t), r = Math.hypot(q[0], q[1]) || 1, k = Math.max(0, r - 13) / r; return [q[0] * k, q[1] * k]; };
  const mots = [mot(j.aos), mot(j.los)];
  // The clock along the path: a dot each minute (2, 5… on a long pass), its hour beside the path.
  const pasMs = ([1, 2, 5, 10, 15, 30, 60, 120].find(m => dur / (m * 60000) <= 7) || 240) * 60000;
  for (let t = Math.ceil(j.aos / pasMs) * pasMs; t < j.los; t += pasMs) {
    if (t - j.aos < 40000 || j.los - t < 40000) continue;
    const q = XY(t), A = XY(t - 5000), B = XY(t + 5000), l = Math.hypot(B[0] - A[0], B[1] - A[1]) || 1;
    // Beside the path, on its outer side (the inner one near the horizon, where the letters would leave the sky).
    let nx = -(B[1] - A[1]) / l, ny = (B[0] - A[0]) / l;
    const dehors = nx * q[0] + ny * q[1] >= 0, bord = Math.hypot(q[0], q[1]) > 78;
    if (dehors === bord) { nx = -nx; ny = -ny; }
    s += '<circle cx="' + q[0].toFixed(1) + '" cy="' + q[1].toFixed(1) + '" r="1.9" fill="#E8F0F7" stroke="#0D151C" stroke-width=".5"/>';
    const tx = q[0] + nx * 11, ty = q[1] + ny * 8;
    if (Math.abs(t - j.culmination.t) > pasMs * 0.4 && mots.every(m => Math.abs(m[0] - tx) > 30 || Math.abs(m[1] - ty) > 8))
      s += '<text x="' + tx.toFixed(1) + '" y="' + (ty + 2.2).toFixed(1) + '" fill="#9AA7B4" font-size="6.2" text-anchor="middle">' + hm(t) + '</text>';
  }
  // AOS (a dot) and LOS (a square), their hours inside the sky.
  const bout = (t, nom, carre) => {
    const q = XY(t), m = mot(t), x = m[0], y = m[1];
    return (carre ? '<rect x="' + (q[0] - 3).toFixed(1) + '" y="' + (q[1] - 3).toFixed(1) + '" width="6" height="6" fill="#0D151C" stroke="#3FE0C8" stroke-width="1.6"/>'
      : '<circle cx="' + q[0].toFixed(1) + '" cy="' + q[1].toFixed(1) + '" r="3.6" fill="#3FE0C8"/>') +
      '<text x="' + x.toFixed(1) + '" y="' + (y + 2.5).toFixed(1) + '" fill="#3FE0C8" font-size="7" font-weight="600" text-anchor="' + (q[0] > 35 ? 'end' : q[0] < -35 ? 'start' : 'middle') +
      '" paint-order="stroke" stroke="#0D151C" stroke-width="2.4">' + nom + ' ' + hm(t) + '</text>';
  };
  s += bout(j.aos, 'AOS', false) + bout(j.los, 'LOS', true);
  // The culmination: an amber ring, its height written toward the zenith (beside it when it is the zenith).
  const c = polaire(j.culmination.az, j.culmination.el), rc = Math.hypot(c[0], c[1]), kc = rc > 16 ? (rc - 12) / rc : 1;
  s += '<circle cx="' + c[0].toFixed(1) + '" cy="' + c[1].toFixed(1) + '" r="4.2" fill="none" stroke="#FFB454" stroke-width="1.6"/>' +
    '<text x="' + (rc > 16 ? c[0] * kc : c[0] + 16).toFixed(1) + '" y="' + ((rc > 16 ? c[1] * kc : c[1]) + 2.6).toFixed(1) +
    '" fill="#FFB454" font-size="7.5" font-weight="600" text-anchor="middle" paint-order="stroke" stroke="#0D151C" stroke-width="2.4">' + Math.round(j.culmination.el) + '°</text>';
  // The Sun when it is up, where it stands at the culmination.
  if (j.soleil && j.soleil.el > 0) {
    const q = polaire(j.soleil.az, j.soleil.el);
    s += '<g><title>Le Soleil à la culmination : ' + Math.round(j.soleil.el) + '° de haut, au ' + apcCap(j.soleil.az) + '</title><circle cx="' + q[0].toFixed(1) + '" cy="' + q[1].toFixed(1) +
      '" r="4" fill="#FFD54A"/><circle cx="' + q[0].toFixed(1) + '" cy="' + q[1].toFixed(1) + '" r="6.4" fill="none" stroke="#FFD54A" stroke-width="1.2" stroke-dasharray="1.6 2.4"/></g>';
  }
  return s;
}
function apcRend() {
  const j = APC.j, b = g('apc'); if (!j || !b) return;
  const u = utc() ? ' UTC' : '', c = j.culmination, so = j.soleil, d = j.doppler, lum = SUV_LUM[j.lum];
  const e = x => String(x == null ? '' : x).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');
  const L = (k, v, t) => '<div class="apc-i"' + (t ? ' title="' + e(t) + '"' : '') + '><b>' + k + '</b><span>' + v + '</span></div>';
  txt('apc-titre', 'Aperçu : ' + j.nom + ', ' + apcJour(j.aos) + ' ' + hm(j.aos) + u);
  txt('apc-retour', E && E.suivi ? '↩ Passage suivi' : '✕ Fermer');
  g('apc-ciel').innerHTML = apcSvg(j);
  let h = '<div class="apc-app"><span class="pastille ' + (j.elMax >= 40 ? 'ok' : j.elMax >= 20 ? '' : 'warn') + '">' + e(j.appreciation.mot) + '</span> ' + e(j.appreciation.raison) + '</div>';
  h += L('Quand', e(jourHeure(j.aos).split(' ')[0]) + ' · <span id="apc-dans"></span>');
  h += L('AOS', hm(j.aos, true) + u + ' · ' + Math.round(j.azAos) + '° ' + apcCap(j.azAos), 'Début du passage : heure et azimut');
  h += L('Max', hm(c.t, true) + u + ' · <b>' + Math.round(c.el) + '°</b> · ' + Math.round(c.az) + '° ' + apcCap(c.az), 'Culmination : heure, élévation et azimut');
  h += L('LOS', hm(j.los, true) + u + ' · ' + Math.round(j.azLos) + '° ' + apcCap(j.azLos), 'Fin du passage : heure et azimut');
  h += L('Durée', duree(j.los - j.aos) + (j.geoAos ? ' <span class="petit">au-dessus des obstacles ; sans obstacle ' + hm(j.geoAos) + '–' + hm(j.geoLos) + '</span>' : ''));
  if (lum) h += L('Satellite', lum[0] + ' ' + { SOLEIL: 'au soleil', PARTIEL: 'soleil et ombre', ECLIPSE: 'en éclipse' }[j.lum],
    'Satellite ' + lum[1] + '. Sur le tracé : trait plein cyan au soleil, tirets gris dans l’ombre de la Terre');
  h += L('Soleil ici', so.el > 0 ? 'levé, ' + Math.round(so.el) + '° ' + apcCap(so.az) : 'couché, ' + Math.round(so.el) + '° (' + (so.nuit ? 'nuit' : 'crépuscule') + ')', 'Le Soleil vu de la station à la culmination du passage');
  h += L('Distance', j.proche.km + ' km à ' + hm(j.proche.t, true), 'La plus petite distance entre la station et le satellite pendant le passage');
  h += L('Doppler', d ? '±' + (d.hz / 1000).toFixed(1).replace('.', ',') + ' kHz à ' + mhz(d.repos) + ' MHz' : '<span class="petit">pas d’émetteur connu</span>',
    d ? 'Le plus grand décalage de la fréquence descendante (' + d.desc + ') pendant le passage : plus haut à l’AOS, plus bas au LOS' : 'Aucun émetteur connu pour ce satellite : pas de Doppler à annoncer');
  if (j.skedsListe && j.skedsListe.length) h += L('📣 Skeds', j.skedsListe.map(k => '<i>' + e(k.call) + '</i> ' + hm(k.de) + '–' + hm(k.a) + (k.mode ? ' ' + e(k.mode) : '') + (k.carres ? ' ' + e(k.carres) : '') +
    (k.commun === false ? ' (pas de fenêtre commune)' : '')).join(' · '), 'Les skeds annoncés sur hams.at pour ce passage');
  if (j.tle) h += L('Éléments', '⚠ ' + j.tleJ + ' j à ce passage : ' + (j.tle === 'VIEUX' ? 'heures peu fiables' : 'heures à quelques secondes ou minutes près'));
  h += '<div class="apc-act"><button type="button" onclick="apcAgenda()" title="' + (j.agenda ? 'Ce passage est à l’agenda : l’en retirer' : 'Mettre ce passage à l’agenda') + '">📅 ' + (j.agenda ? 'Retirer de l’agenda' : 'Mettre à l’agenda') +
    '</button>' + vaBouton(j.catnum, j.aos) + '</div>';
  g('apc-infos').innerHTML = h;
  g('s-ecran').classList.add('apc-on'); b.hidden = false;
  apcTic();
}
/** The agenda's own action for this pass (the 📅 of its row), then the preview read again. */
async function apcAgenda() { const j = APC.j; if (!j) return; await agendaPassage(j.catnum, j.aos); apcCharge(); }
/** Every second: the countdown; back to the live sky when a followed pass begins, when the satellite of the list changes, when the pass is over. */
function apcTic() {
  if (!APC.cle) return;
  const n = Date.now(), pa = E && E.passage, enCours = !!(pa && n >= pa.aos && n <= pa.los), j = APC.j;
  if (enCours && !APC.suiviEnCours) { apcFerme('Le passage suivi commence : retour au ciel en direct'); return; }
  APC.suiviEnCours = enCours;
  if (APC.src === 'suivants' && !(E && E.suivi && E.suivi.catnum === APC.catnum)) { apcFerme(); return; }
  if (!j) return;
  if (n > j.los) { apcFerme(); return; }
  const dans = g('apc-dans'); if (dans) { const t = n < j.aos ? 'dans ' + duree(j.aos - n) : 'en cours'; if (dans.textContent !== t) dans.textContent = t; }
}
document.addEventListener('keydown', ev => {
  const a = document.activeElement;
  if (ev.ctrlKey || ev.altKey || ev.metaKey || g('v-station').hidden || document.querySelector('dialog[open]')) return;
  if ((ev.key === 'Enter' || ev.key === ' ') && a && a.matches && a.matches('tr.apc-l')) { ev.preventDefault(); a.click(); return; }
  if (!APC.cle || (a && (/INPUT|SELECT|TEXTAREA/.test(a.tagName) || a.isContentEditable))) return;
  if (ev.key === 'ArrowDown' || ev.key === 'ArrowUp') { ev.preventDefault(); apcPas(ev.key === 'ArrowDown' ? 1 : -1); }
  else if (ev.key === 'Escape') apcFerme();
});
g('utc').addEventListener('change', () => { if (APC.j) apcRend(); });
suvMarque();
setTimeout(suvPret, 1200); setInterval(suvPret, 10000);
"""
}

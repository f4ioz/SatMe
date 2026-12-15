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
 * The beginner's mission « Premier contact par l’ISS », played over the page by the trio of mascots (Gamma, Kepler,
 * Doppler): seven short steps — the pass, the Doppler shift, the ISS's APRS digipeater, listening, preparing an
 * answer, the log, a recap of three corrected questions — then a badge. What is said and how far one has got is
 * [MissionContenuJs]; the drawings are [MissionMascottesJs].
 *
 * - **Off by default**: the module [MODULE] of [ModulesStation] (Réglages › Modules), switched on by the owner only.
 *   While it is off nothing of the mission shows (its launcher and its settings block stay hidden).
 * - **It never transmits and never presses a command**: it opens a tab or a sub-tab, rings the real element and
 *   talks. The gestures (a filter, a message typed in the form) are the player's own, asked only in the
 *   demonstration (`--demo`, the band `#satme-demo` on the page), where nothing real is opened; outside it the
 *   mission is explanations only. No request is sent: nothing but this browser's storage is written.
 * - Leaving keeps the place (this browser), « Tout recommencer » forgets it; the characters can be switched off
 *   (« sans les personnages »: the useful lines stay, as plain text).
 *
 * In [PagePc]: three lines only, one each for [CSS], [HTML] and [CODE]. No dollar sign in the script (a Kotlin template).
 */
object MissionJs {

    /** The module's id in [ModulesStation]. */
    const val MODULE = "mission"

    const val CSS = MissionMascottesJs.CSS + """
  /* ---------------------------------------------------------------- the beginner's mission (MissionJs): a launcher, a panel over the page, a ring on the real element */
  #mn-lance { position:fixed; right:138px; bottom:36px; z-index:58; display:inline-flex; gap:6px; align-items:center; padding:5px 13px; min-height:0; border-radius:999px; border:0;
    color:#0B1218; font-weight:800; font-size:var(--fs-s); cursor:pointer; background:linear-gradient(120deg, #FFD166, #FF7A59 55%, #C79BFF); box-shadow:0 6px 18px rgba(255,122,89,.4); }
  #mn-lance[hidden] { display:none; }
  #mn-lance:hover { filter:brightness(1.1); }
  #mn-lance .mn-lance-i { display:inline-block; animation:mn-fusee 2.4s ease-in-out infinite; }
  @keyframes mn-fusee { 0%, 100% { transform:translateY(0) rotate(0); } 50% { transform:translateY(-2px) rotate(-8deg); } }
  .mn-reglage { margin-top:10px; padding-top:9px; border-top:1px solid var(--ligne); }
  .mn-reglage[hidden] { display:none; }
  .mn-reglage > b { display:block; margin-bottom:2px; }
  .mn-reglage .ligne { margin-top:6px; }
  #mn-voile { position:fixed; inset:0; z-index:1987; pointer-events:none; background:rgba(4,9,14,.5); }
  #mn-spot { position:fixed; z-index:1988; pointer-events:none; border-radius:10px; border:3px solid var(--mn-c, #FFD166); box-shadow:0 0 18px 4px var(--mn-c, #FFD166);
    transition:left .25s, top .25s, width .25s, height .25s; animation:mn-pouls 1.6s ease-in-out infinite; }
  #mn-voile[hidden], #mn-spot[hidden] { display:none; }
  @keyframes mn-pouls { 50% { border-color:#fff; } }
  #mn-panneau { --mn-c:#FFD166; --mn-q:#FFD166; position:fixed; z-index:1990; left:0; top:0; width:min(440px, calc(100vw - 16px)); max-height:calc(100vh - 20px); display:flex; flex-direction:column;
    border-radius:16px; background:var(--s2); color:var(--texte); border:2px solid var(--mn-c); box-shadow:0 18px 50px rgba(0,0,0,.6), 0 0 0 4px color-mix(in srgb, var(--mn-c) 22%, transparent);
    transition:left .3s ease, top .3s ease, border-color .3s; }
  #mn-panneau[hidden] { display:none; }
  .mn-tete { flex:none; display:flex; align-items:center; gap:6px; padding:6px 8px 6px 12px; border-radius:13px 13px 0 0; color:#0B1218; font-weight:800; font-size:var(--fs-s);
    background:var(--mn-c); background:linear-gradient(100deg, var(--mn-c), color-mix(in srgb, var(--mn-c) 50%, #fff)); }
  .mn-tete .mn-titre { min-width:0; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .mn-tete .mn-pas { margin-left:auto; font:700 var(--fs-xs) var(--mono); background:rgba(11,18,24,.16); border-radius:10px; padding:1px 8px; white-space:nowrap; }
  .mn-tete button { flex:none; background:transparent; border:0; color:#0B1218; font-size:15px; line-height:1; padding:3px 6px; min-height:0; cursor:pointer; border-radius:6px; }
  .mn-tete button:hover { background:rgba(11,18,24,.16); }
  .mn-points { flex:none; display:flex; gap:4px; padding:7px 10px 0; }
  .mn-points button { flex:1; height:7px; min-height:0; padding:0; border:0; border-radius:999px; background:var(--creux); cursor:default; }
  .mn-points button.vu { background:color-mix(in srgb, var(--c) 50%, var(--creux)); cursor:pointer; }
  .mn-points button.ici { background:var(--c); box-shadow:0 0 8px var(--c); }
  .mn-tableau { flex:none; margin:8px 10px 0; border-radius:10px; overflow:hidden; background:#0A0F18; position:relative; color:#E8F0F7; }
  .mn-tableau[hidden] { display:none; }
  .mn-tableau svg.mn-svg { display:block; width:100%; height:auto; }
  .mn-tableau .mn-leg { position:absolute; right:8px; top:5px; font-size:10px; color:#9AA7B4; letter-spacing:.3px; }
  .mn-svg text { font:700 11px system-ui, sans-serif; fill:#C8D4E0; }
  .mn-svg .mn-rep circle { fill:#0A0F18; stroke:#9AA7B4; stroke-width:2; transition:all .3s; }
  .mn-svg .mn-rep text { transition:all .3s; }
  .mn-tableau[data-accent="aos"] .mn-rep[data-r="aos"] circle, .mn-tableau[data-accent="max"] .mn-rep[data-r="max"] circle, .mn-tableau[data-accent="los"] .mn-rep[data-r="los"] circle { fill:var(--k); stroke:#fff; r:7px; }
  .mn-tableau[data-accent="aos"] .mn-rep[data-r="aos"] text, .mn-tableau[data-accent="max"] .mn-rep[data-r="max"] text, .mn-tableau[data-accent="los"] .mn-rep[data-r="los"] text { fill:var(--k); font-size:14px; }
  .mn-svg .mn-dp-f { font:800 15px var(--mono, monospace); fill:#fff; }
  .mn-svg .mn-dp-d { font:800 12px var(--mono, monospace); }
  .mn-svg .mn-lien { fill:none; stroke:rgba(255,255,255,.3); stroke-width:1.3; stroke-dasharray:3 5; }
  .mn-tableau[data-accent="monte"] .mn-lien-m, .mn-tableau[data-accent="descend"] .mn-lien-d { stroke:#FFD166; stroke-width:2; }
  .mn-trames { display:flex; flex-direction:column; gap:2px; padding:5px 8px 7px; }
  .mn-trames code { font:600 11.5px var(--mono, monospace); color:#9AA7B4; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; border-left:3px solid transparent; padding-left:6px; }
  .mn-trames code b { color:#FFD166; }
  .mn-trames code.mn-tr-m { animation:mn-tr-m 5s linear infinite; } .mn-trames code.mn-tr-d { animation:mn-tr-d 5s linear infinite; }
  @keyframes mn-tr-m { 0%, 44% { color:#fff; border-left-color:#3FE0C8; } 50%, 100% { color:#9AA7B4; border-left-color:transparent; } }
  @keyframes mn-tr-d { 0%, 44% { color:#9AA7B4; border-left-color:transparent; } 50%, 94% { color:#fff; border-left-color:#FFD166; } 100% { color:#9AA7B4; } }
  .mn-flux { display:flex; flex-direction:column; gap:3px; padding:22px 8px 8px; min-height:112px; }
  .mn-flux code { font:600 11.5px var(--mono, monospace); color:#E8F0F7; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; border-left:3px solid #FFD166; padding:2px 6px; background:rgba(255,209,102,.08); border-radius:0 6px 6px 0;
    opacity:0; animation:mn-flux 9s ease-out infinite; animation-delay:calc(var(--i) * 1.5s); }
  .mn-flux code b { color:#FFD166; }
  @keyframes mn-flux { 0% { opacity:0; transform:translateX(26px); } 5% { opacity:1; transform:none; background:rgba(255,209,102,.4); } 14% { background:rgba(255,209,102,.08); } 88% { opacity:1; } 96%, 100% { opacity:0; } }
  .mn-registre { display:flex; flex-wrap:wrap; gap:5px; align-items:center; padding:24px 8px 10px; min-height:70px; }
  .mn-registre span { font:700 12px var(--mono, monospace); padding:3px 8px; border-radius:6px; background:#1A2530; border:1px solid #2F4150; color:#E8F0F7; opacity:0; animation:mn-ecrit 7s ease-out infinite; animation-delay:calc(var(--i) * .7s); }
  .mn-registre span.mn-ok { background:#5BD68A; border-color:#5BD68A; color:#0B1218; }
  @keyframes mn-ecrit { 0% { opacity:0; transform:scale(.6); } 6% { opacity:1; transform:scale(1.12); } 10% { transform:none; } 90% { opacity:1; } 97%, 100% { opacity:0; } }
  .mn-medaille { display:flex; justify-content:center; padding:8px 0 4px; background:radial-gradient(circle at 50% 45%, rgba(255,209,102,.28), transparent 62%); }
  .mn-medaille svg { width:132px; height:132px; display:block; }
  .mn-medaille .mn-rayons { transform-origin:60px 60px; animation:mn-tourne 14s linear infinite; }
  .mn-medaille .mn-orbite { transform-origin:60px 60px; animation:mn-tourne 5s linear infinite; }
  @keyframes mn-tourne { to { transform:rotate(360deg); } }
  .mn-plateau { flex:none; display:flex; justify-content:center; align-items:flex-end; gap:14px; height:74px; margin-top:6px; }
  .mn-acteur { opacity:.82; filter:saturate(.85); transform:scale(.78); transform-origin:50% 100%; transition:transform .25s ease, opacity .25s ease, filter .25s ease; }
  .mn-acteur .ma-svg { width:64px; height:64px; }
  .mn-acteur.parle { opacity:1; filter:none; transform:scale(1.08); }
  #mn-panneau.mn-fete .mn-acteur { opacity:1; filter:none; transform:scale(1); }
  .mn-zone { position:relative; flex:1 1 auto; min-height:92px; display:flex; flex-direction:column; margin:9px 10px 0; }
  .mn-bulle { position:relative; flex:1 1 auto; min-height:0; overflow:auto; padding:8px 12px 9px; border-radius:14px; background:var(--s3); border:1px solid var(--ligne-forte);
    border-left:5px solid var(--mn-q); font-size:14px; line-height:1.45; }
  .mn-bulle.neuf { animation:mn-bulle .3s ease-out; }
  @keyframes mn-bulle { from { transform:translateY(6px) scale(.97); opacity:.3; } }
  .mn-pointe { position:absolute; z-index:1; top:-7px; width:14px; height:14px; margin-left:-7px; left:calc(50% + var(--mn-dx, 0px)); background:var(--s3); border-left:1px solid var(--ligne-forte); border-top:1px solid var(--ligne-forte);
    transform:rotate(45deg); transition:left .25s ease; }
  .mn-nom { display:block; font:800 11px/1.3 system-ui, sans-serif; letter-spacing:.8px; text-transform:uppercase; color:var(--mn-q); margin-bottom:2px; }
  .mn-bulle b { color:var(--texte); font-weight:800; }
  .mn-note { margin-top:6px; font-size:var(--fs-xs); color:var(--warn); }
  .mn-geste { display:flex; gap:7px; align-items:center; margin-top:7px; padding:5px 10px; border-radius:10px; border:2px dashed #3FE0C8; background:rgba(63,224,200,.1); font-weight:700; font-size:var(--fs-s); }
  .mn-geste i { font-style:normal; display:inline-block; animation:mn-doigt 1s ease-in-out infinite; }
  .mn-geste.fait { border:2px solid #5BD68A; background:rgba(91,214,138,.16); animation:mn-gagne .7s ease; }
  .mn-geste.fait i { animation:none; }
  @keyframes mn-doigt { 50% { transform:translateX(4px); } }
  @keyframes mn-gagne { 30% { transform:scale(1.05); box-shadow:0 0 0 4px rgba(91,214,138,.4); } }
  .mn-rappel { padding:6px 10px; border-radius:10px; background:rgba(111,140,255,.13); border:1px solid #6F8CFF; border-left-width:5px; font-size:var(--fs-s); line-height:1.45; }
  .mn-rappel > b:first-child { display:block; font-size:var(--fs-xs); text-transform:uppercase; letter-spacing:.7px; color:color-mix(in srgb, #6F8CFF 70%, var(--texte)); }
  .mn-quest { margin:8px 0 6px; font-weight:800; font-size:15px; }
  .mn-choix { display:flex; flex-direction:column; gap:5px; }
  .mn-choix button { text-align:left; white-space:normal; padding:6px 10px; border-radius:10px; border:1px solid var(--ligne-forte); background:var(--s2); color:var(--texte); font-size:14px; cursor:pointer; }
  .mn-choix button:not(:disabled):hover { border-color:var(--mn-c); background:color-mix(in srgb, var(--mn-c) 14%, var(--s2)); }
  .mn-choix button:disabled { cursor:default; opacity:.75; }
  .mn-choix button.bon { opacity:1; border-color:#5BD68A; background:rgba(91,214,138,.18); font-weight:700; }
  .mn-choix button.faux { opacity:1; border-color:#E5484D; background:rgba(229,72,77,.16); }
  .mn-corr { margin-top:7px; padding:6px 10px; border-radius:10px; border:1px solid #5BD68A; border-left-width:5px; background:rgba(91,214,138,.12); font-size:var(--fs-s); line-height:1.45; animation:mn-bulle .3s ease-out; }
  .mn-corr.faux { border-color:#FFB454; background:rgba(255,180,84,.12); }
  .mn-corr > b:first-child { display:block; }
  .mn-fin h3 { margin:0 0 2px; font-size:17px; font-weight:900; }
  .mn-fin .mn-etoiles { font-size:22px; letter-spacing:3px; color:#FFD166; text-shadow:0 0 10px rgba(255,209,102,.6); }
  .mn-fin .mn-etoiles i { font-style:normal; color:var(--ligne-forte); text-shadow:none; }
  .mn-fin p { margin:4px 0 0; font-size:var(--fs-s); }
  .mn-pied { flex:none; display:flex; gap:8px; align-items:center; padding:8px 10px 10px; flex-wrap:wrap; }
  .mn-pied .mn-info { flex:1; min-width:0; font-size:var(--fs-xs); color:var(--texte-2); line-height:1.25; }
  .mn-pied button { min-height:0; padding:6px 14px; border-radius:999px; }
  .mn-pied button.mn-suiv { background:var(--mn-c); border-color:var(--mn-c); color:#0B1218; font-weight:800; }
  .mn-pied button.mn-suiv:not(:disabled):hover { filter:brightness(1.1); border-color:#fff; }
  .mn-pied button.mn-suiv.passe { background:transparent; color:var(--texte-2); border-color:var(--ligne-forte); font-weight:500; }
  .mn-pied button:disabled { opacity:.45; cursor:default; }
  .mn-case { display:inline-flex; gap:4px; align-items:center; font-size:var(--fs-xs); color:var(--texte-2); cursor:pointer; }
  /* Without the characters: the words only. */
  #mn-panneau.mn-sobre .mn-plateau, #mn-panneau.mn-sobre .mn-pointe, #mn-panneau.mn-sobre .mn-nom, #mn-panneau.mn-fete .mn-pointe { display:none; }
  #mn-panneau.mn-sobre .mn-bulle { border-left-color:var(--ligne-forte); }
  @media (max-height: 760px) { .mn-plateau { height:52px; } .mn-acteur .ma-svg { width:46px; height:46px; } .mn-tableau svg.mn-svg { max-height:120px; } }
  @media (prefers-reduced-motion: reduce) {
    #mn-lance .mn-lance-i, #mn-spot, .mn-bulle.neuf, .mn-geste i, .mn-geste.fait, .mn-corr, .mn-medaille .mn-rayons, .mn-medaille .mn-orbite, .mn-trames code.mn-tr-m, .mn-trames code.mn-tr-d { animation:none; }
    .mn-flux code, .mn-registre span { animation:none; opacity:1; }
    #mn-panneau, #mn-spot, .mn-acteur, .mn-pointe { transition:none; }
  }
"""

    const val HTML = """
<button type="button" id="mn-lance" hidden onclick="mnOuvre()"><span class="mn-lance-i" aria-hidden="true">🚀</span><span id="mn-lance-t">Mission</span></button>
<div class="mn-reglage" id="mn-reglage" hidden>
  <b id="mn-r-titre">Mission d’initiation : premier contact par l’ISS</b>
  <div class="petit aide-texte" id="mn-r-aide"></div>
  <div class="petit" id="mn-r-etat"></div>
  <div class="ligne"><button type="button" class="primaire" id="mn-r-go" onclick="mnOuvre()">Commencer la mission</button>
    <button type="button" class="discret" id="mn-r-neuf" onclick="mnRecommence()">Tout recommencer</button>
    <label class="mn-case"><input type="checkbox" id="mn-r-sobre" onchange="mnSobre(this.checked)"> <span id="mn-r-sobre-l">sans les personnages</span></label></div>
</div>
<div id="mn-voile" hidden></div><div id="mn-spot" hidden></div>
<section id="mn-panneau" hidden role="dialog" aria-labelledby="mn-titre">
  <div class="mn-tete"><span aria-hidden="true">🚀</span><span class="mn-titre" id="mn-titre"></span><span class="mn-pas" id="mn-pas"></span>
    <button type="button" id="mn-neuf" onclick="mnRecommence()" title="Tout recommencer" aria-label="Tout recommencer">↺</button>
    <button type="button" id="mn-x" onclick="mnQuitte()" title="Quitter la mission (tu reprendras ici)" aria-label="Quitter la mission">✕</button></div>
  <div class="mn-points" id="mn-points"></div>
  <div class="mn-tableau" id="mn-tableau" hidden></div>
  <div class="mn-plateau" id="mn-plateau" aria-hidden="true"></div>
  <div class="mn-zone"><span class="mn-pointe" id="mn-pointe" aria-hidden="true"></span><div class="mn-bulle" id="mn-bulle" aria-live="polite" tabindex="-1"></div></div>
  <div class="mn-pied"><button type="button" id="mn-prec" onclick="mnPrecedent()">Retour</button>
    <span class="mn-info"><span id="mn-info"></span><br><label class="mn-case"><input type="checkbox" id="mn-sobre" onchange="mnSobre(this.checked)"> <span id="mn-sobre-l">sans les personnages</span></label></span>
    <button type="button" class="mn-suiv" id="mn-suiv" onclick="mnSuivant()">Suivant</button></div>
</section>
"""

    const val CODE = MissionContenuJs.PUR + MissionMascottesJs.CODE + """
// ------------------------------------------------------------------ the beginner's mission over the page (MissionJs)
// It shows and talks: a tab (vue), a sub-tab of the APRS tab (mnSousOnglet), a ring on the real element. It never presses a command and sends no request.
const MNS = { p: mnNeuf(), ouvert: false, sobre: false, badge: false, cle: '', tableau: null, minuterie: 0, horloge: 0, t0: 0, tm: 0, reprise: false };
const MN_COULEURS = { gamma: '#4FC3FF', kepler: '#F2B544', doppler: '#FF7A59' };
const MN_PLACES = { gamma: -78, kepler: 0, doppler: 78 };
const mnEsc = x => String(x == null ? '' : x).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
/** The mission's little markup: **bold**; everything else escaped. */
const mnFmt = x => mnEsc(x).replace(/\*\*(.+?)\*\*/g, (m, a) => '<b>' + a + '</b>');
const mnLangue = () => (typeof GD !== 'undefined' && GD && GD.d && GD.d.langue) || 'fr';
const mnM = (k, ...a) => mnMot(k, mnLangue(), ...a);
const mnTx = x => mnT(x, mnLangue());
const mnCalme = () => !!(window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches);
/** The module « Mission d’initiation » is switched on (Réglages › Modules; off by default). */
function mnActif() { return !window.SATME_TELEPHONE && typeof MOD !== 'undefined' && !!MOD && Array.isArray(MOD.modules) && MOD.modules.some(m => m.id === 'mission' && m.on); }
/** This page is the demonstration's (its band is on it): the only place where gestures are asked. */
function mnDemo() { return !!document.getElementById('satme-demo'); }
function mnOpt() { return { demo: mnDemo(), sobre: MNS.sobre, maintenant: Date.now() }; }
function mnCharge() {
  let b = null, s = false;
  try { b = localStorage.getItem(MN_CLE); s = localStorage.getItem(MN_CLE + '.sobre') === '1'; } catch (x) {}
  MNS.p = mnLit(b); MNS.sobre = s;
}
function mnGarde() { try { localStorage.setItem(MN_CLE, mnEcrit(MNS.p)); } catch (x) {} }

// ------------------------------------------------------------------ the drawings of the steps (ours; the night sky of the films)
const MN_SAT = '<rect x="-30" y="-5" width="20" height="10" rx="2" fill="#2D4FA8"/><rect x="10" y="-5" width="20" height="10" rx="2" fill="#2D4FA8"/><path d="M-20 -5v10M20 -5v10" stroke="#8FB0FF" stroke-width=".8"/>' +
  '<rect x="-9" y="-7" width="18" height="14" rx="4" fill="#F2B544"/><path d="M0 -7v-6" stroke="#FF6FAE" stroke-width="1.2"/><circle cx="0" cy="-14" r="2" fill="#FF6FAE"/>';
const MN_CIEL = '<rect width="400" height="150" fill="#0A0F18"/><g fill="#fff" opacity=".55"><circle cx="24" cy="18" r="1"/><circle cx="88" cy="42" r=".8"/><circle cx="140" cy="14" r="1.1"/><circle cx="232" cy="52" r=".8"/>' +
  '<circle cx="292" cy="20" r="1"/><circle cx="352" cy="46" r=".9"/><circle cx="380" cy="12" r="1"/><circle cx="60" cy="78" r=".7"/><circle cx="330" cy="84" r=".7"/></g>' +
  '<path d="M-20 152Q200 106 420 152Z" fill="#12304A"/><path d="M-20 152Q200 106 420 152" fill="none" stroke="#2A6FA8" stroke-width="2"/>';
const mnMaison = (x, y, nom, c) => '<g transform="translate(' + x + ',' + y + ')"><path d="M0 0v-17M-6 -17h12M-4 -13h8M-2 -9h4" stroke="' + c + '" stroke-width="1.6" stroke-linecap="round" fill="none"/>' +
  '<path d="M-9 0v-6l9 -6l9 6v6z" fill="' + c + '" opacity=".9"/></g>' + (nom ? '<text x="' + x + '" y="' + (y + 14) + '" text-anchor="middle">' + mnEsc(nom) + '</text>' : '');
function mnTabPassage() {
  const arc = 'M46 136Q200 -64 354 136';
  return '<svg class="mn-svg" viewBox="0 0 400 150" role="img" aria-label="AOS, ' + mnEsc(mnM('elMax')) + ', LOS">' + MN_CIEL +
    '<path d="' + arc + '" fill="none" stroke="rgba(255,255,255,.45)" stroke-width="1.5" stroke-dasharray="4 6"/>' + mnMaison(200, 130, '', '#3FE0C8') +
    '<g class="mn-rep" data-r="aos" style="--k:#5BD68A"><circle cx="46" cy="136" r="5"/><text x="50" y="118" text-anchor="middle">AOS</text></g>' +
    '<g class="mn-rep" data-r="max" style="--k:#FFD166"><circle cx="200" cy="36" r="5"/><text x="200" y="20" text-anchor="middle">' + mnEsc(mnM('elMax')) + '</text></g>' +
    '<g class="mn-rep" data-r="los" style="--k:#FF7A59"><circle cx="354" cy="136" r="5"/><text x="350" y="118" text-anchor="middle">LOS</text></g>' +
    (mnCalme() ? '<g transform="translate(200,36) scale(.62)">' + MN_SAT + '</g>'
      : '<g><g transform="scale(.62)">' + MN_SAT + '</g><animateMotion dur="7s" repeatCount="indefinite" path="' + arc + '"/></g>') + '</svg>';
}
function mnTabDoppler() {
  return '<svg class="mn-svg" viewBox="0 0 400 150" role="img" aria-label="Doppler">' + MN_CIEL + '<path d="M30 34H370" class="mn-lien"/>' + mnMaison(200, 130, '', '#3FE0C8') +
    '<path id="mn-dp-onde" d="" fill="none" stroke="#4F8BFF" stroke-width="2" stroke-linecap="round"/><g id="mn-dp-iss" transform="translate(60,34)"><g transform="scale(.62)">' + MN_SAT + '</g></g>' +
    '<rect x="8" y="98" width="150" height="44" rx="8" fill="rgba(10,15,24,.82)" stroke="#2F4150"/><text x="16" y="113">' + mnEsc(mnM('recu')) + '</text>' +
    '<text id="mn-dp-f" class="mn-dp-f" x="16" y="130">145,8250 MHz</text><text id="mn-dp-d" class="mn-dp-d" x="150" y="113" text-anchor="end" fill="#4F8BFF"></text></svg>' +
    '<span class="mn-leg">' + mnEsc(mnM('illustration')) + '</span>';
}
/** The Doppler drawing's clock: the ISS goes by, its wave squeezed (blue) then stretched (red), the frequency received sliding ±3.5 kHz around 145.825 MHz. */
function mnDopplerTic() {
  const iss = document.getElementById('mn-dp-iss'), onde = document.getElementById('mn-dp-onde'); if (!iss || !onde) return;
  const acc = document.getElementById('mn-tableau').dataset.accent;
  const u = mnCalme() ? (acc === 'part' ? 0.86 : 0.14) : ((Date.now() - MNS.t0) % 9000) / 9000;
  const x = 30 + 340 * u, y = 34, sx = 200, sy = 112, dx = sx - x, h = sy - y, len = Math.sqrt(dx * dx + h * h);
  const vr = Math.max(-1, Math.min(1, dx / len / 0.909)), khz = 3.5 * vr;
  iss.setAttribute('transform', 'translate(' + x.toFixed(1) + ',' + y + ')');
  const lam = 15 * (1 - 0.5 * vr), ph = Date.now() / 110, ux = dx / len, uy = h / len;
  let d = '';
  for (let i = 0; i <= 48; i++) {
    const s = 12 + (len - 22) * i / 48, a = 4.5 * Math.sin(2 * Math.PI * s / lam - ph);
    d += (i ? 'L' : 'M') + (x + ux * s - uy * a).toFixed(1) + ' ' + (y + uy * s + ux * a).toFixed(1);
  }
  onde.setAttribute('d', d);
  const c = vr >= 0 ? '#4F8BFF' : '#FF5A5A';
  onde.setAttribute('stroke', c);
  const f = document.getElementById('mn-dp-f'), dl = document.getElementById('mn-dp-d');
  f.textContent = (145.825 + khz / 1000).toFixed(4).replace('.', ',') + ' MHz';
  dl.textContent = (khz >= 0 ? '+' : '−') + Math.abs(khz).toFixed(1).replace('.', ',') + ' kHz'; dl.setAttribute('fill', c);
}
function mnTabRelais(retour) {
  const pq = (chemin, kp, op) => mnCalme() ? '' : '<circle r="6" fill="#FFD166" stroke="#fff" stroke-width="1.5" opacity="0"><animateMotion dur="5s" repeatCount="indefinite" calcMode="linear" keyTimes="0;0.05;0.45;0.5;0.9;1" keyPoints="' + kp + '" path="' + chemin + '"/>' +
    '<animate attributeName="opacity" dur="5s" repeatCount="indefinite" calcMode="discrete" keyTimes="0;0.05;0.45;0.5;0.9;1" values="' + op + '"/></circle>';
  return '<svg class="mn-svg" viewBox="0 0 400 150" role="img" aria-label="' + mnEsc(mnM('schema')) + '">' + MN_CIEL +
    '<path class="mn-lien mn-lien-m" d="M70 112L190 44"/><path class="mn-lien mn-lien-d" d="M210 44L330 112"/>' + (retour ? '<path class="mn-lien mn-lien-d" d="M186 50L82 116"/>' : '') +
    '<g transform="translate(200,34)">' + MN_SAT + '</g><text x="200" y="14" text-anchor="middle" fill="#FFD166">ISS · RS0ISS</text>' +
    mnMaison(70, 130, mnM('toi'), '#3FE0C8') + mnMaison(330, 130, mnM('loin'), '#C79BFF') +
    pq('M70 112L196 42', '0;0;1;1;1;1', '0;1;0;0;0;0') + pq('M204 42L330 112', '0;0;0;0;1;1', '0;0;0;1;0;0') + (retour ? pq('M190 48L80 114', '0;0;0;0;1;1', '0;0;0;1;0;0') : '') +
    '</svg><span class="mn-leg">' + mnEsc(mnM('schema')) + ' · 145,825 MHz</span>' +
    '<div class="mn-trames"><code class="mn-tr-m">↑ TOI&gt;APRS,<b>ARISS</b>:Bonjour via ISS</code><code class="mn-tr-d">↓ TOI&gt;APRS,<b>RS0ISS*</b>:Bonjour via ISS' + (retour ? ' ✓' : '') + '</code></div>';
}
function mnTabEcoute() {
  const l = ['RS0ISS&gt;APRS:ARISS-International Space Station', 'QE4ABC&gt;APRS,<b>RS0ISS*</b>:Via l’ISS (fictif)', 'QI1XYZ&gt;APRS,<b>RS0ISS*</b>:Via l’ISS (fictif)', 'QG7ISS&gt;APRS,<b>RS0ISS*</b>::QF4DMO :73 via l’ISS'];
  return '<span class="mn-leg">' + mnEsc(mnM('exemple')) + '</span><div class="mn-flux">' + l.map((x, i) => '<code style="--i:' + i + '">' + x + '</code>').join('') + '</div>';
}
function mnTabCarnet() {
  const l = ['14:32 UTC', 'QG7ISS', 'ISS', 'APRS'];
  return '<span class="mn-leg">' + mnEsc(mnM('exemple')) + '</span><div class="mn-registre">' + l.map((x, i) => '<span style="--i:' + i + '">' + x + '</span>').join('') + '<span class="mn-ok" style="--i:' + l.length + '">✓</span></div>';
}
function mnTabBadge() {
  let r = '';
  for (let i = 0; i < 12; i++) r += '<path d="M60 60L' + (60 + 58 * Math.cos(i * Math.PI / 6)).toFixed(1) + ' ' + (60 + 58 * Math.sin(i * Math.PI / 6)).toFixed(1) + '" stroke="#FFD166" stroke-width="3" stroke-linecap="round" opacity=".35"/>';
  return '<div class="mn-medaille"><svg viewBox="0 0 120 120" role="img" aria-label="' + mnEsc(mnM('badge')) + '"><g class="mn-rayons">' + r + '</g>' +
    '<path d="M44 78l-10 34 16 -8 6 14 6 -30zM76 78l10 34 -16 -8 -6 14 -6 -30z" fill="#FF7A59"/>' +
    '<circle cx="60" cy="54" r="36" fill="#FFD166" stroke="#B07A1A" stroke-width="3"/><circle cx="60" cy="54" r="29" fill="#0B1730"/>' +
    '<circle cx="60" cy="54" r="11" fill="#2F7BE0"/><path d="M52 50q5 -5 9 0t8 2" stroke="#3DDC84" stroke-width="3" fill="none" stroke-linecap="round"/>' +
    '<ellipse cx="60" cy="54" rx="24" ry="9" fill="none" stroke="#fff" stroke-width="1.2" stroke-dasharray="2 3" transform="rotate(-24 60 54)"/>' +
    '<g class="mn-orbite" style="transform-origin:60px 54px"><g transform="translate(60,31) scale(.3)">' + MN_SAT + '</g></g></svg></div>';
}
function mnTableau(nom) {
  return nom === 'passage' ? mnTabPassage() : nom === 'doppler' ? mnTabDoppler() : nom === 'relais' ? mnTabRelais(false) : nom === 'retour' ? mnTabRelais(true) :
    nom === 'ecoute' ? mnTabEcoute() : nom === 'carnet' ? mnTabCarnet() : nom === 'badge' ? mnTabBadge() : '';
}

// ------------------------------------------------------------------ what a moment needs on the screen: its tab, its sub-tab (nothing else is touched)
/** Sub-tab [p] of the APRS tab, opened as a click on its own tab does. */
function mnSousOnglet(p) {
  const b = document.querySelector('.aq-onglets button[data-p="' + p + '"]');
  if (b && !b.hidden && b.getAttribute('aria-selected') !== 'true') b.click();
}
function mnPrepare(e, l) {
  const o = (l && l.vue) || e.vue;
  if (o && typeof vue === 'function') {
    const v = document.getElementById('v-' + o), b = document.querySelector('#onglets button[data-v="' + o + '"]');
    if (v && v.hidden && b && !b.hidden) vue(o);
  }
  const pan = !(l && l.vue && l.vue !== e.vue) && ((l && l.pan) || e.pan);
  if (pan) mnSousOnglet(pan);
  // The log's view (« Contacts »), as its own button shows it.
  const cv = l && l.carnet && document.getElementById('cr-' + l.carnet);
  if (cv && cv.hidden && typeof vueCarnet === 'function') vueCarnet(l.carnet);
}
/** The page's element a line shows, when it is on the screen. */
function mnCible(sel) {
  if (!sel) return null;
  let c = null; try { c = document.querySelector(sel); } catch (x) { c = null; }
  if (!c || c.closest('[hidden]') || c.closest('.mod-off')) return null;
  const r = c.getBoundingClientRect();
  return r.width > 0 && r.height > 0 ? c : null;
}
/** What the player was asked to do himself is done (read on the page; nothing is done for him). */
function mnGesteVu(id) {
  if (id === 'viasat') { const b = document.getElementById('aq-viasat'); return !!b && b.getAttribute('aria-pressed') === 'true'; }
  if (id === 'message') { const d = document.getElementById('ae-dest'), t = document.getElementById('ae-texte'); return !!d && !!t && !d.closest('[hidden]') && d.value.trim().length >= 3 && t.value.trim().length >= 2; }
  return false;
}

// ------------------------------------------------------------------ the panel
function mnActeurs(qui, humeur, fete) {
  return ['gamma', 'kepler', 'doppler'].map(k => '<div class="mn-acteur' + (k === qui ? ' parle' : '') + '">' + mnDessin(k, fete ? 'rit' : k === qui ? humeur : 'neutre') + '</div>').join('');
}
function mnRend() {
  const P = document.getElementById('mn-panneau'); if (!MNS.ouvert || !P) return;
  const o = mnOpt(), p = MNS.p, m = mnMoment(p, o), e = MN.etapes[m.etape], n = MN.etapes.length;
  const fin = MNS.badge && !!p.badge;
  P.style.setProperty('--mn-c', fin ? '#FFD166' : e.couleur);
  document.getElementById('mn-spot').style.setProperty('--mn-c', e.couleur);
  P.classList.toggle('mn-sobre', MNS.sobre); P.classList.toggle('mn-fete', fin);
  document.getElementById('mn-titre').textContent = fin ? mnM('badgeSous') : mnM('mission') + ' · ' + mnTx(e.titre);
  document.getElementById('mn-pas').textContent = mnM('etape', m.etape + 1, n);
  document.getElementById('mn-sobre').checked = MNS.sobre; document.getElementById('mn-sobre-l').textContent = mnM('sobre');
  document.getElementById('mn-sobre').parentElement.title = mnM('sobreAide');
  document.getElementById('mn-points').innerHTML = MN.etapes.map((x, i) => '<button type="button" data-i="' + i + '" style="--c:' + x.couleur + '" class="' + (i === m.etape && !fin ? 'ici' : i <= p.max ? 'vu' : '') + '"' +
    (i <= p.max ? '' : ' disabled') + ' title="' + mnEsc((i + 1) + ' · ' + mnTx(x.titre)) + '" aria-label="' + mnEsc(mnM('etape', i + 1, n) + ' : ' + mnTx(x.titre)) + '"></button>').join('');
  document.getElementById('mn-points').querySelectorAll('button:not(:disabled)').forEach(b => b.onclick = () => { MNS.badge = false; if (mnVa(MNS.p, +b.dataset.i)) { mnGarde(); mnRend(); } });
  const T = document.getElementById('mn-tableau'), tab = fin ? 'badge' : e.tableau;
  if (MNS.tableau !== tab) { MNS.tableau = tab; T.innerHTML = mnTableau(tab); T.hidden = !tab; MNS.t0 = Date.now(); }
  T.dataset.accent = (!fin && m.sorte === 'ligne' && m.ligne.accent) || '';
  const B = document.getElementById('mn-bulle'), S = document.getElementById('mn-suiv'), R = document.getElementById('mn-prec'), A = document.getElementById('mn-plateau');
  const cle = [m.etape, m.k, fin, MNS.sobre, m.choix, p.gestes.length].join(':'), neuf = cle !== MNS.cle;
  MNS.cle = cle;
  let qui = 'kepler', humeur = 'content', html = '';
  S.className = 'mn-suiv'; S.disabled = false; R.disabled = m.premier; R.textContent = mnM('precedent');
  if (fin) {
    const b = mnBilan(p, o);
    html = '<div class="mn-fin"><h3>🏅 ' + mnEsc(mnM('badge')) + '</h3><div class="mn-etoiles" title="' + mnEsc(mnM('etoiles', b.etoiles, b.etoilesMax)) + '">' + '★'.repeat(b.etoiles) + '<i>' + '★'.repeat(b.etoilesMax - b.etoiles) + '</i></div>' +
      '<p><b>' + mnEsc(mnM('bilanQuestions', b.justes, b.questions)) + '</b>' + (b.gestes ? ' · ' + mnEsc(mnM('bilanGestes', b.gestesFaits, b.gestes)) : '') + '</p><p>' + mnEsc(mnM('badgeEtApres')) + '</p></div>';
    S.textContent = mnM('fermer'); R.textContent = mnM('revoir'); R.disabled = false;
  } else if (m.sorte === 'ligne') {
    const l = m.ligne, geste = o.demo && l.geste ? l.geste : '', fait = !!geste && p.gestes.indexOf(geste) >= 0;
    qui = l.q; humeur = fait ? 'rit' : l.h;
    const texte = mnFmt(mnTx(l.t));
    html = '<span class="mn-nom">' + MN_NOMS[qui] + '</span><div>' + (l.g && !MNS.sobre ? mnGlisse(texte, l.g) : texte) + '</div>' +
      (geste ? '<div class="mn-geste' + (fait ? ' fait' : '') + '"><i aria-hidden="true">' + (fait ? '✓' : '👉') + '</i> ' + mnEsc(mnM(fait ? 'gesteFait' : 'geste')) + '</div>' : '') +
      (l.cible ? '<div class="mn-note" id="mn-absent" hidden>' + mnEsc(mnM('absent')) + '</div>' : '') + (MNS.reprise ? '<div class="mn-note" style="color:var(--texte-2)">' + mnEsc(mnM('reprise')) + '</div>' : '');
    if (geste && !fait) { S.textContent = mnM('gestePasse'); S.classList.add('passe'); } else S.textContent = mnM('suivant');
  } else {
    const q = m.question, rep = m.choix != null ? mnRepond(p, q.id, m.choix) : null;
    qui = q.q; humeur = rep ? (rep.juste ? 'rit' : 'clin') : 'reflechit';
    html = '<span class="mn-nom">' + MN_NOMS[qui] + ' · ' + mnEsc(mnM('question', m.numero, MN.questions.length)) + '</span>' +
      '<div class="mn-rappel"><b>' + mnEsc(mnM('rappel')) + '</b>' + mnFmt(mnTx(q.rappel)) + '</div><div class="mn-quest">' + mnFmt(mnTx(q.question)) + '</div>' +
      '<div class="mn-choix">' + q.choix.map((c, i) => '<button type="button" data-c="' + i + '"' + (rep ? ' disabled' : '') + ' class="' + (rep ? (i === q.bon ? 'bon' : i === rep.choix ? 'faux' : '') : '') + '">' +
        (rep ? (i === q.bon ? '✓ ' : i === rep.choix ? '✗ ' : '') : '') + mnFmt(mnTx(c)) + '</button>').join('') + '</div>' +
      (rep ? '<div class="mn-corr' + (rep.juste ? '' : ' faux') + '"><b>' + mnEsc(mnM(rep.juste ? 'juste' : 'faux')) + '</b>' +
        (rep.juste ? '' : mnFmt(mnTx(rep.pourquoi)) + ' ' + mnEsc(mnM('bonne')) + '<b>' + mnFmt(mnTx(q.choix[q.bon])) + '</b>. ') + mnFmt(mnTx(rep.explication)) + '</div>' : '');
    S.textContent = mnM(m.dernier ? 'voirBadge' : 'questionSuivante'); S.disabled = !rep;
  }
  P.style.setProperty('--mn-q', MN_COULEURS[qui]);
  document.getElementById('mn-pointe').style.setProperty('--mn-dx', MN_PLACES[qui] + 'px');
  if (neuf) {
    A.innerHTML = MNS.sobre ? '' : mnActeurs(qui, humeur, fin);
    B.innerHTML = html; B.scrollTop = 0;
    B.classList.remove('neuf'); void B.offsetWidth; B.classList.add('neuf');
    B.querySelectorAll('.mn-choix button:not(:disabled)').forEach(b => b.onclick = () => { if (mnRepond(MNS.p, m.question.id, +b.dataset.c)) { mnGarde(); mnRend(); } });
    if (!fin) {
      mnPrepare(e, m.sorte === 'ligne' ? m.ligne : null);
      const c = m.sorte === 'ligne' ? mnCible(m.ligne.cible) : null;
      if (c && typeof gdDefile === 'function') gdDefile(c);
    }
    // The keyboard goes to « Suivant », unless the player is typing in the page (a gesture).
    const ou = document.activeElement;
    if (!ou || ou === document.body || P.contains(ou)) { try { (S.disabled ? B : S).focus({ preventScroll: true }); } catch (x) {} }
    MNS.tm = Date.now();
  }
  document.getElementById('mn-info').textContent = mnM(o.demo ? 'demoBandeau' : 'reelBandeau');
  mnPlace();
}
/** The ring on the element shown, the rest dimmed (clicks go through), the panel where it hides the element least. */
function mnPlace() {
  const P = document.getElementById('mn-panneau'), V = document.getElementById('mn-voile'), Sp = document.getElementById('mn-spot');
  if (!MNS.ouvert || !P || P.hidden) return;
  const m = mnMoment(MNS.p, mnOpt()), c = MNS.badge && MNS.p.badge ? null : m.sorte === 'ligne' ? mnCible(m.ligne.cible) : null;
  const W = document.documentElement.clientWidth || innerWidth, H = document.documentElement.clientHeight || innerHeight;
  const bw = P.offsetWidth, bh = P.offsetHeight, px = (el, r) => { for (const k in r) el.style[k] = Math.round(r[k]) + 'px'; };
  let cible = null;
  if (c) {
    const r = c.getBoundingClientRect(), d = 5;
    cible = { x0: Math.max(3, r.left - d), y0: Math.max(3, r.top - d), x1: Math.min(W - 3, r.right + d), y1: Math.min(H - 3, r.bottom + d) };
    if (cible.x1 - cible.x0 < 8 || cible.y1 - cible.y0 < 8) cible = null;
  }
  V.hidden = Sp.hidden = !cible;
  // An element that is not on the screen (its module off, a tile removed): said after a moment, the mission goes on.
  const abs = document.getElementById('mn-absent');
  if (abs) abs.hidden = !!cible || Date.now() - (MNS.tm || 0) < 1500;
  if (cible) {
    px(Sp, { left: cible.x0, top: cible.y0, width: cible.x1 - cible.x0, height: cible.y1 - cible.y0 });
    V.style.clipPath = 'polygon(evenodd, 0 0, ' + W + 'px 0, ' + W + 'px ' + H + 'px, 0 ' + H + 'px, 0 0, ' + cible.x0 + 'px ' + cible.y0 + 'px, ' + cible.x1 + 'px ' + cible.y0 + 'px, ' +
      cible.x1 + 'px ' + cible.y1 + 'px, ' + cible.x0 + 'px ' + cible.y1 + 'px, ' + cible.x0 + 'px ' + cible.y0 + 'px)';
  }
  // Where the panel may stand: the corners (bottom first), clear of the menu's rail, the status bar and the demonstration's band.
  const rail = (document.getElementById('onglets') || { getBoundingClientRect: () => ({ right: 0 }) }).getBoundingClientRect().right;
  const g0 = Math.max(8, Math.min(rail, 200) + 12), d0 = Math.max(8, W - bw - 14), bas = Math.max(8, H - bh - 34), haut = Math.min(54, bas);
  const bande = document.getElementById('satme-demo'), rb = bande ? bande.getBoundingClientRect() : null;
  const couvre = (x, y, r) => r ? Math.max(0, Math.min(x + bw, r.x1) - Math.max(x, r.x0)) * Math.max(0, Math.min(y + bh, r.y1) - Math.max(y, r.y0)) : 0;
  const places = [[d0, bas], [g0, bas], [d0, haut], [g0, haut], [Math.max(8, (W - bw) / 2), bas]];
  let mieux = places[0], note = Infinity;
  places.forEach((q, i) => {
    const s = couvre(q[0], q[1], cible) + 4 * couvre(q[0], q[1], rb ? { x0: rb.left, y0: rb.top, x1: rb.right, y1: rb.bottom } : null) + i;
    if (s < note) { note = s; mieux = q; }
  });
  px(P, { left: mieux[0], top: mieux[1] });
}
addEventListener('resize', () => { if (MNS.ouvert) mnPlace(); });

// ------------------------------------------------------------------ the player's buttons
function mnSuivant() {
  if (!MNS.ouvert) return;
  MNS.reprise = false;
  if (MNS.badge && MNS.p.badge) { mnQuitte(); return; }
  const m = mnMoment(MNS.p, mnOpt());
  if (mnAvance(MNS.p, mnOpt())) { if (MNS.p.badge) MNS.badge = true; mnGarde(); }
  else if (MNS.p.badge && m.dernier) MNS.badge = true;
  mnRend();
}
function mnPrecedent() {
  if (!MNS.ouvert) return;
  MNS.reprise = false;
  // From the badge: the mission seen again from its first step, nothing forgotten.
  if (MNS.badge && MNS.p.badge) { MNS.badge = false; mnVa(MNS.p, 0); mnGarde(); mnRend(); return; }
  if (mnRecule(MNS.p, mnOpt())) mnGarde();
  mnRend();
}
function mnSobre(v) {
  MNS.sobre = !!v;
  try { localStorage.setItem(MN_CLE + '.sobre', v ? '1' : '0'); } catch (x) {}
  mnRend(); mnBouton();
}
/** Everything forgotten (asked first): the place, the gestures, the answers, the badge. */
async function mnRecommence() {
  if (!(await msgDemande(mnM('confirmer')))) return;
  MNS.p = mnNeuf(); MNS.badge = false; MNS.cle = ''; MNS.reprise = false;
  mnGarde(); mnRend(); mnBouton();
}
/** The mission opened where it was left (the badge when it is won). Nothing when the module is off. */
function mnOuvre() {
  if (!mnActif()) return;
  if (typeof GD !== 'undefined' && GD && GD.v && typeof fermeVisite === 'function') fermeVisite(false);
  for (const id of ['gd-dlg', 'gd-bv-dlg', 'aide-dlg']) { const d = document.getElementById(id); if (d && d.open) d.close(); }
  mnCharge();
  MNS.ouvert = true; MNS.badge = !!MNS.p.badge; MNS.cle = ''; MNS.tableau = null;
  MNS.reprise = !MNS.p.badge && (MNS.p.etape > 0 || MNS.p.ligne > 0);
  document.getElementById('mn-panneau').hidden = false;
  mnRend(); mnBouton();
  clearInterval(MNS.minuterie); MNS.minuterie = setInterval(mnTic, 400);
  clearInterval(MNS.horloge); MNS.horloge = setInterval(() => { if (MNS.tableau === 'doppler') mnDopplerTic(); }, mnCalme() ? 600 : 50);
}
/** The mission left: the place is kept, the page is as it was. */
function mnQuitte() {
  if (!MNS.ouvert) return;
  MNS.ouvert = false;
  clearInterval(MNS.minuterie); clearInterval(MNS.horloge);
  mnGarde();
  for (const id of ['mn-panneau', 'mn-voile', 'mn-spot']) document.getElementById(id).hidden = true;
  mnBouton();
}
function mnTic() {
  if (!MNS.ouvert) return;
  if (!mnActif() || (typeof GD !== 'undefined' && GD && GD.v)) { mnQuitte(); return; }
  const o = mnOpt(), m = mnMoment(MNS.p, o);
  if (o.demo && m.sorte === 'ligne' && m.ligne.geste && mnGesteVu(m.ligne.geste) && mnGesteFait(MNS.p, m.ligne.geste)) { mnGarde(); mnRend(); return; }
  mnPlace();
}
document.addEventListener('keydown', e => {
  if (!MNS.ouvert || e.ctrlKey || e.altKey || e.metaKey) return;
  const t = e.target, saisie = t && (/^(INPUT|TEXTAREA|SELECT)/.test(t.tagName) || t.isContentEditable);
  if (e.key === 'Escape' && !document.querySelector('dialog[open]')) mnQuitte();
  else if (!saisie && e.key === 'ArrowRight' && !document.getElementById('mn-suiv').disabled) mnSuivant();
  else if (!saisie && e.key === 'ArrowLeft' && !document.getElementById('mn-prec').disabled) mnPrecedent();
});

// ------------------------------------------------------------------ the launcher and the settings block: there only while the module is on
function mnBouton() {
  const on = mnActif(), L = document.getElementById('mn-lance'), R = document.getElementById('mn-reglage');
  if (!L || !R) return;
  if (!on && MNS.ouvert) mnQuitte();
  L.hidden = !on || MNS.ouvert; R.hidden = !on;
  if (!on) return;
  if (!MNS.ouvert) mnCharge();
  const p = MNS.p, n = MN.etapes.length, b = mnBilan(p, mnOpt()), entame = p.etape > 0 || p.ligne > 0;
  L.title = mnM('lancer');
  L.querySelector('.mn-lance-i').textContent = p.badge ? '🏅' : '🚀';
  document.getElementById('mn-lance-t').textContent = mnM('mission') + (p.badge ? '' : entame ? ' ' + (p.etape + 1) + '/' + n : '');
  document.getElementById('mn-r-titre').textContent = mnM('carteTitre');
  document.getElementById('mn-r-aide').textContent = mnM('carteAide');
  document.getElementById('mn-r-etat').textContent = p.badge ? mnM('etatFini', b.etoiles, b.etoilesMax) : entame ? mnM('etatEnCours', p.etape + 1, n) : mnM('etatNeuf');
  document.getElementById('mn-r-go').textContent = p.badge ? mnM('revoir') : entame ? mnM('reprendre', p.etape + 1) : mnM('commencer');
  document.getElementById('mn-r-neuf').textContent = mnM('recommencer'); document.getElementById('mn-r-neuf').hidden = !entame && !p.badge;
  document.getElementById('mn-r-sobre').checked = MNS.sobre; document.getElementById('mn-r-sobre-l').textContent = mnM('sobre');
}
// Its settings block lives in Réglages › Aide et affichage, under the guided tours.
(function () { const c = document.getElementById('gd-carte'), r = document.getElementById('mn-reglage'); if (c && r) c.appendChild(r); })();
setInterval(mnBouton, 1000);
"""
}

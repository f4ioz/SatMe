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
 * « Agenda › Calendrier »: a month, a week or a day (a list on a phone) of
 * what is planned — the appointments, the SSTV/SSDV campaigns as coloured
 * spans, every pass of the campaigns and of the followed satellites (AOS–LOS,
 * highest elevation), the activities announced online; the past greyed with
 * what became of it. A pass clicked: its details, its campaign, « Annuler ce
 * passage ». Data from `/api/calendrier?de=&a=`. Put into [PagePc.HTML]; no
 * Kotlin template here (no dollar sign at all in these strings).
 */
object CalendrierJs {

    const val CSS = """
  /* ---------------------------------------------------------------- Agenda › Calendrier (CalendrierJs) */
  .cal { display:flex; flex-direction:column; gap:8px; min-height:0; }
  .cld-barre { display:flex; flex-wrap:wrap; gap:6px 10px; align-items:center; flex:none; padding:9px 14px; border-radius:var(--r3, 12px);
    background:linear-gradient(100deg, color-mix(in srgb, var(--info) 62%, #0B1624), color-mix(in srgb, var(--rx) 58%, #0B1624)); box-shadow:0 6px 18px rgba(0,0,0,.28); position:relative; }
  .cld-barre .cld-titre { font-size:24px; font-weight:900; min-width:200px; text-transform:capitalize; letter-spacing:.02em; color:#fff; text-shadow:0 2px 6px rgba(0,0,0,.35); }
  .cld-barre button { background:rgba(255,255,255,.14); border-color:rgba(255,255,255,.35); color:#fff; border-radius:999px; }
  .cld-barre button:hover { background:rgba(255,255,255,.26); }
  .cld-vues button.actif { background:#fff; color:#10263d; border-color:#fff; font-weight:800; }
  .cld-vues { display:inline-flex; gap:2px; }
  .cld-filtres { display:inline-flex; flex-wrap:wrap; gap:4px 10px; font-size:var(--fs-s); color:rgba(255,255,255,.92); }
  .cld-barre .petit { color:rgba(255,255,255,.8); }
  .cld-corps { display:grid; grid-template-columns:minmax(0,1fr) 330px; gap:10px; min-height:0; flex:1; }
  .cld-grille { min-height:0; display:flex; flex-direction:column; border:1px solid var(--ligne); border-radius:var(--r3, 12px); background:var(--s1); overflow:hidden; box-shadow:0 10px 30px rgba(0,0,0,.25); }
  .cld-cote { min-height:0; overflow:auto; margin:0; }
  .cld-js { display:grid; grid-template-columns:repeat(7, minmax(0,1fr)); flex:none; border-bottom:1px solid var(--ligne); }
  .cld-js div { padding:7px 8px; font-size:var(--fs-s); font-weight:800; letter-spacing:.08em; text-transform:uppercase; color:var(--rx); text-align:center; background:color-mix(in srgb, var(--rx) 7%, transparent); }
  .cld-js div:nth-child(n+6) { color:#F2B544; }
  .cld-mois { display:grid; grid-template-columns:repeat(7, minmax(0,1fr)); grid-template-rows:repeat(6, minmax(0,1fr)); flex:1; min-height:0; }
  .cld-j { border-right:1px solid var(--ligne); border-bottom:1px solid var(--ligne); padding:2px 3px 3px; min-height:0; overflow:auto; cursor:pointer; display:flex; flex-direction:column; gap:2px; }
  .cld-j:nth-child(7n) { border-right:none; }
  .cld-j:nth-child(7n), .cld-j:nth-child(7n-1) { background:color-mix(in srgb, var(--texte) 3%, transparent); }
  .cld-j.autre { background:var(--s0); }
  .cld-j.autre .cld-n { color:var(--texte-3); }
  .cld-j.passe { background:rgba(0,0,0,.12); }
  .cld-j.choisi { box-shadow:inset 0 0 0 2px var(--info); }
  .cld-j.auj { background:color-mix(in srgb, #F2B544 13%, var(--s1)); box-shadow:inset 0 0 0 3px #F2B544; }
  .cld-n { font-size:var(--fs-m, 13px); font-weight:800; color:var(--texte-2); display:flex; justify-content:space-between; position:sticky; top:0; background:inherit; }
  .cld-j.auj .cld-n b { background:#F2B544; color:#2b1c00; border-radius:999px; padding:0 9px; }
  .cld-j.auj .cld-n::after { content:'🔔'; font-size:13px; }
  .cld-span { font-size:11px; line-height:17px; height:17px; padding:0 8px; border-radius:999px; font-weight:700; white-space:nowrap; overflow:hidden; text-overflow:ellipsis;
    background:color-mix(in srgb, var(--c) 30%, transparent); border:1px solid color-mix(in srgb, var(--c) 80%, transparent); color:var(--texte); cursor:pointer; flex:none; }
  .cld-span.act { background:transparent; border:1px dashed var(--c); color:var(--texte-2); }
  .cld-span.rdv { --c:var(--info); }
  .cld-span.suite { border-radius:0; border-left-color:transparent; border-right-color:transparent; margin:0 -3px; }
  .cld-span.fini, .cld-span.off { opacity:.5; }
  .cld-span.supp { text-decoration:line-through; }
  .cld-p { font-size:11.5px; line-height:17px; padding:0 9px 0 6px; border-radius:999px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; cursor:pointer; flex:none;
    font-weight:800; color:#fff; text-shadow:0 1px 2px rgba(0,0,0,.45); border:1px solid color-mix(in srgb, var(--c) 85%, #fff 15%);
    background:linear-gradient(180deg, color-mix(in srgb, var(--c) 82%, #fff 6%), color-mix(in srgb, var(--c) 66%, #000)); box-shadow:0 2px 5px rgba(0,0,0,.28); }
  .cld-p::before { content:'🛰'; font-size:.95em; margin-right:3px; text-shadow:none; }
  .cld-p:hover { filter:brightness(1.12); }
  .cld-p.fav { background:linear-gradient(180deg, color-mix(in srgb, var(--c) 46%, transparent), color-mix(in srgb, var(--c) 30%, transparent)); border-style:solid; color:var(--texte); text-shadow:none; box-shadow:none; }
  .cld-fav { font-size:11px; line-height:17px; font-weight:800; color:#2b1c00; padding:0 9px; flex:none; border-radius:999px; background:linear-gradient(90deg, #F2B544, #FFD580); align-self:flex-start; max-width:100%; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .cld-p.passe { opacity:.5; }
  .cld-p.st-ANNULE, .cld-p.st-CHEVAUCHE, .cld-p.st-ECARTE { text-decoration:line-through; opacity:.6; }
  .cld-p.st-MANQUE { opacity:.45; border-style:dashed; }
  .cld-p.st-EN_COURS { box-shadow:0 0 0 1px var(--ambre); }
  .cld-p.susp { opacity:.55; border-style:dashed; }
  .cld-p.choisi, .cld-span.choisi { outline:3px solid #fff; outline-offset:1px; }
  .cld-p i { font-style:normal; }
  /* The week: the days' spans above, the hours below (scrolling inside). */
  .cld-sem { display:flex; flex-direction:column; flex:1; min-height:0; }
  .cld-sem-t { display:grid; grid-template-columns:44px repeat(7, minmax(0,1fr)); flex:none; border-bottom:1px solid var(--ligne); }
  .cld-sem-t > div { padding:3px 4px; min-width:0; display:flex; flex-direction:column; gap:2px; max-height:120px; overflow:auto; }
  .cld-sem-t .cld-n { cursor:pointer; }
  .cld-sem-c { flex:1; min-height:0; overflow:auto; }
  .cld-sem-h { display:grid; grid-template-columns:44px repeat(7, minmax(0,1fr)); position:relative; height:calc(24 * var(--h-cal, 30px)); }
  .cld-heures div { height:var(--h-cal, 30px); font-size:10px; color:var(--texte-3); text-align:right; padding-right:4px; box-sizing:border-box; border-top:1px solid var(--ligne); }
  .cld-col { position:relative; border-left:1px solid var(--ligne);
    background:repeating-linear-gradient(to bottom, var(--ligne) 0 1px, transparent 1px var(--h-cal, 30px)); }
  .cld-col.auj { background-color:color-mix(in srgb, #F2B544 10%, transparent); box-shadow:inset 0 0 0 2px #F2B544; }
  .cld-col .cld-p { position:absolute; left:2px; right:2px; min-height:17px; white-space:normal; overflow:hidden; border-radius:10px; }
  .cld-now { position:absolute; left:0; right:0; height:0; border-top:2px solid var(--tx); z-index:2; pointer-events:none; }
  /* The passes as a frieze, drawn by the Planning tab (OngletPlanning): one lane a satellite, each pass a block with its elevation arc. */
  .cld-pl { flex:1; min-height:0; overflow:auto; position:relative; }
  .cld-pl-in { position:relative; min-height:100%; }
  .cld-pl-axe { display:flex; position:sticky; top:0; z-index:4; background:var(--s1); border-bottom:2px solid var(--ligne); }
  .cld-pl-coin { width:150px; flex:none; position:sticky; left:0; z-index:5; background:var(--s1); font-size:var(--fs-xs); color:var(--texte-3); padding:7px 10px; }
  .cld-pl-axe .h { flex:none; box-sizing:border-box; padding:6px 0 6px 6px; font-size:var(--fs-s); font-weight:800; color:var(--texte-2); border-left:2px solid var(--ligne); }
  .cld-pl-l { display:flex; height:62px; border-bottom:1px solid var(--ligne); }
  .cld-pl-l:nth-child(odd) { background:color-mix(in srgb, var(--texte) 3%, transparent); }
  .cld-pl-nom { width:150px; flex:none; position:sticky; left:0; z-index:3; background:var(--s1); display:flex; align-items:center; gap:8px; padding:0 8px 0 12px; font-weight:800;
    font-size:var(--fs-m, 13px); border-right:2px solid var(--ligne); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .cld-pl-l:nth-child(odd) .cld-pl-nom { background:color-mix(in srgb, var(--texte) 3%, var(--s1)); }
  .cld-pl-nom i { width:12px; height:12px; border-radius:50%; background:var(--c); flex:none; box-shadow:0 0 8px var(--c); }
  .cld-pl-piste { position:relative; flex:none; height:100%;
    background:repeating-linear-gradient(to right, var(--ligne) 0 1px, transparent 1px calc(var(--pxh) / 2)); }
  .cld-pb { position:absolute; top:7px; bottom:7px; min-width:30px; border-radius:12px; cursor:pointer; overflow:hidden; color:#fff;
    border:1px solid color-mix(in srgb, var(--c) 85%, #fff 15%); background:linear-gradient(180deg, color-mix(in srgb, var(--c) 86%, #fff 6%), color-mix(in srgb, var(--c) 62%, #000));
    box-shadow:0 4px 10px rgba(0,0,0,.35); }
  .cld-pb:hover { filter:brightness(1.12); z-index:2; }
  .cld-pb svg { position:absolute; inset:0; width:100%; height:100%; }
  .cld-pb b { position:absolute; left:0; right:0; bottom:1px; text-align:center; font-size:11px; font-weight:800; text-shadow:0 1px 2px rgba(0,0,0,.6); }
  .cld-pb.fav { opacity:.82; }
  .cld-pb.passe { opacity:.42; filter:saturate(.6); }
  .cld-pb.st-ANNULE, .cld-pb.st-CHEVAUCHE, .cld-pb.st-ECARTE { opacity:.4; background:repeating-linear-gradient(45deg, color-mix(in srgb, var(--c) 50%, #000) 0 6px, color-mix(in srgb, var(--c) 30%, #000) 6px 12px); }
  .cld-pb.st-EN_COURS { box-shadow:0 0 0 2px #F2B544, 0 0 16px #F2B544; }
  .cld-pb.choisi { outline:3px solid #fff; outline-offset:1px; z-index:2; }
  .cld-pl-now { position:absolute; top:0; bottom:0; width:4px; margin-left:-2px; background:#F2B544; box-shadow:0 0 14px #F2B544; border-radius:2px; z-index:3; pointer-events:none; }
  .cld-pl-now::before { content:'🔔'; position:absolute; top:36px; left:-9px; font-size:16px; }
  .cld-pl-vide { padding:14px; color:var(--texte-2); font-size:var(--fs-s); }
  /* The day (and the phone): a list. */
  .cld-liste { flex:1; min-height:0; overflow:auto; padding:6px 8px; display:flex; flex-direction:column; gap:4px; }
  .cld-liste .cld-p, .cld-liste .cld-span { font-size:var(--fs-s); line-height:20px; height:auto; white-space:normal; }
  .cld-liste h4 { margin:6px 0 2px; font-size:var(--fs-s); color:var(--texte-2); text-transform:capitalize; }
  .cld-cote dl { display:grid; grid-template-columns:max-content minmax(0,1fr); gap:3px 10px; margin:6px 0; font-size:var(--fs-s); }
  .cld-cote dt { color:var(--texte-2); }
  .cld-cote dd { margin:0; }
  .cld-cote .cld-act { display:flex; flex-wrap:wrap; gap:4px; margin-top:8px; }
  .cld-cote .cld-pt { display:flex; align-items:center; gap:6px; }
  .cld-cote .cld-pt i { width:10px; height:10px; border-radius:50%; background:var(--c); flex:none; }
  .cld-jliste { display:flex; flex-direction:column; gap:3px; margin-top:6px; }
  .cld-jl { display:grid; grid-template-columns:minmax(0,170px) minmax(0,1fr); gap:6px; align-items:center; }
  .cld-jl .petit { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .cld-leg { display:flex; flex-wrap:wrap; gap:4px 10px; font-size:var(--fs-xs); color:var(--texte-2); margin-top:8px; }
  .cld-leg span { display:inline-flex; align-items:center; gap:4px; }
  .cld-leg i { width:9px; height:9px; border-radius:2px; background:var(--c); }
  @media (min-width:1101px) and (min-height:600px) {
    #ag-p-cal:not([hidden]) { display:flex; flex-direction:column; }
    #ag-p-cal .cal { flex:1; }
  }
  @media (max-width:1100px) { .cld-corps { grid-template-columns:minmax(0,1fr); } .cld-grille { height:72vh; } }
  @media (max-width:700px) { .cld-vues button[data-v="mois"], .cld-vues button[data-v="semaine"] { display:none; } .cld-grille { height:auto; max-height:70vh; } }
"""

    const val HTML = """
  <div class="st-pan" id="ag-p-cal">
<div class="cal" id="cal">
  <div class="cld-barre">
    <button onclick="calVa(-1)" title="Avant" aria-label="Avant">‹</button><button onclick="calAujourdhui()">Aujourd’hui</button><button onclick="calVa(1)" title="Après" aria-label="Après">›</button>
    <span class="cld-titre" id="cld-titre"></span>
    <span class="cld-vues" id="cld-vues"><button data-v="mois" onclick="calVue('mois')">Mois</button><button data-v="semaine" onclick="calVue('semaine')">Semaine</button><button data-v="jour" onclick="calVue('jour')">Jour</button></span>
    <span class="cld-filtres">
      <label><input type="checkbox" id="cld-f-rdv" checked onchange="calDessine()"> rendez-vous</label>
      <label><input type="checkbox" id="cld-f-camp" checked onchange="calDessine()"> campagnes</label>
      <label><input type="checkbox" id="cld-f-fav" checked onchange="calDessine()"> passages des favoris</label>
      <label><input type="checkbox" id="cld-f-act" checked onchange="calDessine()"> activités annoncées</label>
    </span>
    <span class="petit" id="cld-etat"></span>
  </div>
  <div class="cld-corps">
    <div class="cld-grille" id="cld-grille"></div>
    <div class="carte cld-cote" id="cld-cote"><div class="t">Détails</div><div class="petit">Un jour ou un passage : ses détails ici.</div></div>
  </div>
</div>
  </div>
"""

    const val JS = """
// ------------------------------------------------------------------ Agenda › Calendrier: month, week, day (read from api/calendrier)
const CLD = { vue: 'mois', ref: null, d: null, sel: null, jour: null, cle: '', charge: 0 };
try { const x = localStorage.getItem('cld-vue'); if (x === 'mois' || x === 'semaine' || x === 'jour') CLD.vue = x; } catch (e) {}
const CAL_COUL = ['#3FE0C8', '#FFB454', '#B07CFF', '#6F8CFF', '#FF7AA8', '#5BD68A', '#FFD166', '#4FC3F7', '#FF8A65', '#C5E1A5', '#E57373', '#80CBC4'];
const CAL_ST = { PREVU: 'prévu', EN_COURS: 'en cours', FAIT: 'reçu', ECARTE: 'écarté', ARRETE: 'arrêté', INTERROMPU: 'interrompu', CHEVAUCHE: 'perdu (autre passage)', ANNULE: 'annulé', MANQUE: 'manqué' };
const CAL_ICO = { FAIT: '✓', MANQUE: '✗', ECARTE: '⊘', ARRETE: '■', INTERROMPU: '⚠', ANNULE: '⊘', CHEVAUCHE: '⊘', EN_COURS: '●' };
/** A satellite's colour, the same everywhere (its NORAD number, else its name). */
function calCouleur(n, nom) {
  let h = Number(n) || 0;
  if (!h) for (const ch of String(nom || '')) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return CAL_COUL[h % CAL_COUL.length];
}
const calTel = () => matchMedia('(max-width:700px)').matches;
/** Midnight of [d]'s day (the page's clock: this browser's, or UTC when ticked). */
function calMinuit(d) { const x = new Date(d); return utc() ? new Date(Date.UTC(x.getUTCFullYear(), x.getUTCMonth(), x.getUTCDate())) : new Date(x.getFullYear(), x.getMonth(), x.getDate()); }
/** The day [n] days after [d] (00:00 that day: 23 or 25 h when the clocks change). */
function calPlus(d, n) { return utc() ? new Date(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate() + n)) : new Date(d.getFullYear(), d.getMonth(), d.getDate() + n); }
const calJ = d => utc() ? d.getUTCDate() : d.getDate();
const calM = d => utc() ? d.getUTCMonth() : d.getMonth();
const calJs = d => ((utc() ? d.getUTCDay() : d.getDay()) + 6) % 7;
const CAL_JOURS = ['lun.', 'mar.', 'mer.', 'jeu.', 'ven.', 'sam.', 'dim.'];
const CAL_MOIS = ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'];
const calCle = d => calMinuit(d).getTime();
/** « jeu. 29/10 00:00 » on the page's clock. */
function calQuand(ms) { const d = new Date(ms); return CAL_JOURS[calJs(d)] + ' ' + String(calJ(d)).padStart(2, '0') + '/' + String(calM(d) + 1).padStart(2, '0') + ' ' + hm(ms); }
/** « heure de Paris », « UTC ». */
function calZone() {
  if (utc()) return 'UTC';
  let z = ''; try { z = Intl.DateTimeFormat().resolvedOptions().timeZone || ''; } catch (e) {}
  return z && z.indexOf('/') > 0 ? 'heure de ' + z.split('/').pop().replace(/_/g, ' ') : 'heure locale';
}
/** « du jeu. 29/10 00:00 au dim. 01/11 23:59 (heure de Paris) ». */
function calPeriode(de, a) { return 'du ' + calQuand(de) + ' au ' + calQuand(a) + ' (' + calZone() + ')'; }
/** The range the view shows: [start, end) and its days. */
function calPortee() {
  const r = calMinuit(CLD.ref || Date.now());
  let d0, n;
  if (CLD.vue === 'mois' && !calTel()) { const p = utc() ? new Date(Date.UTC(r.getUTCFullYear(), r.getUTCMonth(), 1)) : new Date(r.getFullYear(), r.getMonth(), 1); d0 = calPlus(p, -calJs(p)); n = 42; }
  else if (CLD.vue === 'semaine' && !calTel()) { d0 = calPlus(r, -calJs(r)); n = 7; }
  else { d0 = r; n = calTel() ? 3 : 1; }
  const jours = []; for (let i = 0; i < n; i++) jours.push(calPlus(d0, i));
  return { de: d0.getTime(), a: calPlus(d0, n).getTime(), jours: jours };
}
async function calCharge(force) {
  const p = calPortee(), cle = p.de + ':' + p.a;
  if (!force && cle === CLD.cle && Date.now() - CLD.charge < 60000) { calDessine(); return; }
  CLD.cle = cle; CLD.charge = Date.now();
  txt('cld-etat', 'lecture…');
  let j = null; try { j = await (await fetch('api/calendrier?de=' + p.de + '&a=' + p.a)).json(); } catch (e) {}
  if (CLD.cle !== cle) return;
  if (!j || !j.ok) { txt('cld-etat', (j && j.erreur) || 'calendrier indisponible'); return; }
  CLD.d = j; txt('cld-etat', '');
  calDessine();
}
function calVue(v) { CLD.vue = v; try { localStorage.setItem('cld-vue', v); } catch (e) {} calCharge(); }
function calVa(s) {
  const r = calMinuit(CLD.ref || Date.now());
  CLD.ref = CLD.vue === 'mois' && !calTel() ? (utc() ? new Date(Date.UTC(r.getUTCFullYear(), r.getUTCMonth() + s, 1)) : new Date(r.getFullYear(), r.getMonth() + s, 1))
    : calPlus(r, s * (CLD.vue === 'semaine' && !calTel() ? 7 : calTel() ? 3 : 1));
  calCharge();
}
function calAujourdhui() { CLD.ref = calMinuit(Date.now()); CLD.jour = CLD.ref.getTime(); calCharge(); }
/** Opened at [ms] (a campaign's start, a pass), [sel] chosen: from the campaign's editor, the lists. */
function calendrierOuvre(ms, sel) {
  vue('agenda');
  const b = document.querySelector('#v-agenda .st-nav button[data-p="ag-p-cal"]'); if (b) b.click();
  CLD.ref = calMinuit(ms || Date.now()); CLD.jour = CLD.ref.getTime(); CLD.sel = sel || null;
  calCharge(true);
}
/** The items kept by the filters. */
function calItems() {
  if (!CLD.d) return [];
  const f = id => g(id).checked;
  return CLD.d.items.filter(x => x.sorte === 'agenda' ? f('cld-f-rdv') : x.sorte === 'campagne' ? f('cld-f-camp') : x.sorte === 'activite' ? f('cld-f-act') :
    x.source === 'campagne' ? f('cld-f-camp') : f('cld-f-fav'));
}
const calDe = x => x.sorte === 'passage' ? x.aos : x.de;
const calA = x => x.sorte === 'passage' ? x.los : Math.max(x.a, x.de);
const calSur = (x, d0, d1) => calDe(x) < d1 && calA(x) >= d0;
function calIdent(x) { return x.sorte + ':' + (x.sorte === 'passage' ? x.catnum + ':' + x.aos + ':' + (x.campagne || x.source) : x.id); }
function calCoul(x) { return x.sorte === 'agenda' ? 'var(--info)' : calCouleur(x.catnum, x.sat); }
/** A pass's chip: « 23:25 RS18S 28° ». */
function calPuce(x, style) {
  const cl = 'cld-p' + (x.source !== 'campagne' ? ' fav' : '') + (x.passe ? ' passe' : '') + (x.statut ? ' st-' + x.statut : '') + (x.suspendue ? ' susp' : '') +
    (CLD.sel === calIdent(x) ? ' choisi' : '');
  const ico = x.statut && CAL_ICO[x.statut] ? '<i>' + CAL_ICO[x.statut] + '</i> ' : x.source === 'campagne' ? '<i>🤖</i> ' : '';
  const t = (x.nom ? x.nom + ' — ' : '') + x.sat + ' · ' + calQuand(x.aos) + ' → ' + hm(x.los) + ' · ' + x.el + '° max' + (x.statut ? ' · ' + (CAL_ST[x.statut] || x.statut) : '') +
    (x.images ? ' · ' + x.images + ' image' + (x.images > 1 ? 's' : '') : '') + (x.raison ? ' · ' + x.raison : '');
  return '<div class="' + cl + '" style="--c:' + calCoul(x) + (style || '') + '" title="' + escA(t) + '" data-k="' + escA(calIdent(x)) + '" onclick="calChoisit(event, this.dataset.k)">' +
    ico + hm(x.aos) + ' ' + esc(calCourt(x.sat)) + ' ' + x.el + '°' + (x.images ? ' · ' + x.images + '🖼' : '') + '</div>';
}
/** « SAKHACUBE-CHOLBON (RS18S) » → « RS18S »: the short name in a chip. */
function calCourt(s) { const m = /\(([^)]{2,12})\)\s*(?![\s\S])/.exec(s || ''); return m ? m[1] : String(s || '').slice(0, 14); }
/** A span (a campaign, an activity, an appointment): its words on its first day of the row only. */
function calBarre(x, premier) {
  const cl = 'cld-span' + (x.sorte === 'activite' ? ' act' : x.sorte === 'agenda' ? ' rdv' : '') + (x.terminee || x.passe ? ' fini' : '') + (x.sorte === 'campagne' && !x.active ? ' off' : '') +
    (x.campagneSupprimee ? ' supp' : '') + (premier ? '' : ' suite') + (CLD.sel === calIdent(x) ? ' choisi' : '');
  const ico = x.sorte === 'activite' ? '📡 ' : x.sorte === 'agenda' ? '📅 ' : '🤖 ';
  const t = (x.sorte === 'activite' ? 'Annoncé : ' : x.sorte === 'agenda' ? 'Rendez-vous : ' : 'Campagne : ') + x.titre + ' · ' + calPeriode(x.de, calA(x)) +
    (x.terminee ? ' · terminée' : '') + (x.campagneSupprimee ? ' · campagne supprimée' : '');
  return '<div class="' + cl + '" style="--c:' + calCoul(x) + '" title="' + escA(t) + '" data-k="' + escA(calIdent(x)) + '" onclick="calChoisit(event, this.dataset.k)">' +
    (premier ? ico + esc(x.sorte === 'agenda' && x.a <= x.de ? hm(x.de) + ' ' + x.titre : x.titre) : '&nbsp;') + '</div>';
}
function calTitre(p) {
  const r = calMinuit(CLD.ref || Date.now());
  if (CLD.vue === 'mois' && !calTel()) return CAL_MOIS[calM(r)] + ' ' + (utc() ? r.getUTCFullYear() : r.getFullYear());
  const a = p.jours[0], b = p.jours[p.jours.length - 1];
  return p.jours.length === 1 ? CAL_JOURS[calJs(a)] + ' ' + calJ(a) + ' ' + CAL_MOIS[calM(a)] : calJ(a) + ' ' + (calM(a) !== calM(b) ? CAL_MOIS[calM(a)] + ' ' : '') + '– ' + calJ(b) + ' ' + CAL_MOIS[calM(b)];
}
function calDessine() {
  const grille = g('cld-grille'); if (!grille) return;
  document.querySelectorAll('#cld-vues button').forEach(b => b.classList.toggle('actif', b.dataset.v === (calTel() ? 'jour' : CLD.vue)));
  const p = calPortee();
  txt('cld-titre', calTitre(p));
  if (!CLD.d) { grille.innerHTML = '<div class="petit" style="padding:10px">lecture…</div>'; return; }
  const l = calItems(), auj = calCle(Date.now()), now = Date.now();
  const spans = l.filter(x => x.sorte !== 'passage').sort((a, b) => a.de - b.de), pass = l.filter(x => x.sorte === 'passage').sort((a, b) => a.aos - b.aos);
  // Kept scrolled where it was (the week's hours).
  const defile = grille.querySelector('.cld-sem-c, .cld-liste'), haut = defile ? defile.scrollTop : null;
  if (CLD.vue === 'mois' && !calTel()) {
    let h = '<div class="cld-js">' + CAL_JOURS.map(j => '<div>' + j + '</div>').join('') + '</div><div class="cld-mois">';
    const mois = calM(calMinuit(CLD.ref || Date.now()));
    p.jours.forEach((d, i) => {
      const d0 = d.getTime(), d1 = calPlus(d, 1).getTime(), k = d0;
      const cl = 'cld-j' + (calM(d) !== mois ? ' autre' : '') + (k === auj ? ' auj' : '') + (d1 <= now ? ' passe' : '') + (CLD.jour === k ? ' choisi' : '');
      const sp = spans.filter(x => calSur(x, d0, d1) && (x.sorte !== 'agenda' || x.a > x.de)), ps = pass.filter(x => x.aos >= d0 && x.aos < d1);
      const rdv = spans.filter(x => x.sorte === 'agenda' && x.a <= x.de && x.de >= d0 && x.de < d1);
      const fv = ps.filter(x => x.source !== 'campagne'), nf = fv.length, hf = nf ? Math.max.apply(null, fv.map(x => x.el)) : 0;
      h += '<div class="' + cl + '" data-j="' + k + '" onclick="calJour(+this.dataset.j)"><div class="cld-n"><b>' + calJ(d) + '</b>' + (ps.length - nf ? '<span class="petit" title="Passages des campagnes">🤖 ' + (ps.length - nf) + '</span>' : '') + '</div>' +
        sp.map(x => calBarre(x, calDe(x) >= d0 || i % 7 === 0)).join('') + rdv.map(x => calBarre(x, true)).join('') + ps.filter(x => x.source === 'campagne').map(x => calPuce(x)).join('') +
        // The followed satellites' passes, many a day: counted here, listed in the week, the day and the side panel.
        (nf ? '<div class="cld-fav" title="Les passages des satellites suivis ce jour : cliquer le jour, ou la semaine">★ ' + nf + ' passage' + (nf > 1 ? 's' : '') + (hf ? ' · ' + hf + '°' : '') + '</div>' : '') + '</div>';
    });
    grille.innerHTML = h + '</div>';
  } else if (CLD.vue === 'semaine' && !calTel()) {
    const H = 30;
    let t = '<div class="cld-sem"><div class="cld-sem-t"><div></div>' + p.jours.map(d => {
      const d0 = d.getTime(), d1 = calPlus(d, 1).getTime();
      return '<div><div class="cld-n" data-j="' + d0 + '" onclick="calJour(+this.dataset.j)"><b>' + CAL_JOURS[calJs(d)] + ' ' + calJ(d) + '</b></div>' +
        spans.filter(x => calSur(x, d0, d1)).map(x => calBarre(x, true)).join('') + '</div>';
    }).join('') + '</div><div class="cld-sem-c"><div class="cld-sem-h" style="--h-cal:' + H + 'px"><div class="cld-heures">' +
      Array.from({ length: 24 }, (_, i) => '<div>' + String(i).padStart(2, '0') + ':00</div>').join('') + '</div>';
    p.jours.forEach(d => {
      const d0 = d.getTime(), d1 = calPlus(d, 1).getTime(), lg = (d1 - d0) / 3600000;
      const ps = pass.filter(x => x.aos < d1 && x.los >= d0);
      // Passes at the same time side by side: lanes within each group of passes that overlap, the group's width shared.
      const place = [], larg = []; let groupe = [], voies = [], finG = -Infinity;
      const ferme = () => { groupe.forEach(i => larg[i] = Math.max(1, voies.length)); groupe = []; voies = []; };
      ps.forEach((x, i) => {
        if (x.aos >= finG) ferme();
        let v = voies.findIndex(f => f <= x.aos); if (v < 0) { v = voies.length; voies.push(0); }
        voies[v] = x.los + 60000; finG = Math.max(finG, x.los + 60000); place[i] = v; groupe.push(i);
      });
      ferme();
      t += '<div class="cld-col' + (d0 === auj ? ' auj' : '') + '" data-j="' + d0 + '" onclick="if (event.target === this) calJour(+this.dataset.j)">' + ps.map((x, i) => {
        const y = Math.max(0, (x.aos - d0) / 3600000) * H * 24 / lg, hh = Math.max(15, (Math.min(x.los, d1) - Math.max(x.aos, d0)) / 3600000 * H * 24 / lg);
        return calPuce(x, ';top:' + y.toFixed(1) + 'px;height:' + hh.toFixed(1) + 'px;left:calc(' + (place[i] * 100 / larg[i]).toFixed(2) + '% + 2px);right:auto;width:calc(' + (100 / larg[i]).toFixed(2) + '% - 4px)');
      }).join('') + (now >= d0 && now < d1 ? '<div class="cld-now" style="top:' + ((now - d0) / 3600000 * H * 24 / lg).toFixed(1) + 'px"></div>' : '') + '</div>';
    });
    grille.innerHTML = t + '</div></div></div>';
    const c = grille.querySelector('.cld-sem-c');
    if (haut != null) c.scrollTop = haut; else { const k = pass.find(x => x.los > now) || pass[0]; c.scrollTop = k ? Math.max(0, (new Date(k.aos).getHours() - 2) * H) : 7 * H; }
  } else {
    let h = '<div class="cld-liste">';
    p.jours.forEach(d => {
      const d0 = d.getTime(), d1 = calPlus(d, 1).getTime();
      const sp = spans.filter(x => calSur(x, d0, d1)), ps = pass.filter(x => x.aos >= d0 && x.aos < d1);
      h += '<h4>' + CAL_JOURS[calJs(d)] + ' ' + calJ(d) + ' ' + CAL_MOIS[calM(d)] + (d0 === auj ? ' · aujourd’hui' : '') + '</h4>' + sp.map(x => calBarre(x, true)).join('') +
        (ps.map(x => calPuce(x)).join('') || (sp.length ? '' : '<div class="petit">rien de prévu</div>'));
    });
    grille.innerHTML = h + '</div>';
    if (haut != null) grille.querySelector('.cld-liste').scrollTop = haut;
  }
  calCote();
}
function calJour(k) { CLD.jour = k; CLD.sel = null; calDessine(); }
function calChoisit(ev, k) { if (ev) ev.stopPropagation(); CLD.sel = k; calDessine(); }
/** The side panel: the item chosen, else the day chosen (its passes), else the legend. */
function calCote() {
  const c = g('cld-cote'); if (!c || !CLD.d) return;
  const x = CLD.sel ? CLD.d.items.find(i => calIdent(i) === CLD.sel) : null;
  let h = '';
  const dd = (t, v) => '<dt>' + t + '</dt><dd>' + v + '</dd>';
  if (x && x.sorte === 'passage') {
    const camp = x.campagne && AP && AP.campagnes ? AP.campagnes.find(k => k.id === x.campagne) : null;
    h = '<div class="t cld-pt" style="--c:' + calCoul(x) + '"><i></i>' + esc(x.sat) + '</div><dl>' +
      dd('Passage', esc(calQuand(x.aos)) + ' → ' + hm(x.los) + ' <span class="petit">(' + calZone() + ')</span>') + dd('Durée', duree(x.los - x.aos)) + dd('Élévation max', x.el + '°') +
      dd('Pour', x.source === 'campagne' ? '🤖 campagne « ' + esc(x.nom) + ' »' : x.choisi ? '📌 programmé' : x.source === 'veille' ? 'mode automatique' : 'satellite favori') +
      (x.statut ? dd('État', '<span class="pastille ap-st-' + esc(x.statut) + '">' + esc(CAL_ST[x.statut] || x.statut) + '</span>' + (x.suspendue ? ' <span class="petit">(campagne suspendue)</span>' : '') + (x.raison ? '<div class="petit">' + esc(x.raison) + '</div>' : '')) : '') +
      (x.images ? dd('Images', x.images + (x.ssdvImages ? ' <span class="petit">(dont ' + x.ssdvImages + ' SSDV, ' + x.ssdvPaquets + ' paquets)</span>' : '')) : '') + (x.enregistrement ? dd('Enregistrement', '<span class="petit">' + esc(x.enregistrement) + '</span>') : '') +
      (x.prep && !x.passe ? dd('Chaîne prête', hm(x.prep)) : '') + (camp ? dd('Chaîne', esc(apChaineTexte(camp))) : '') + '</dl>';
    const a = [];
    if (x.source === 'campagne' && !x.passe && (x.statut === 'PREVU' || x.statut === 'CHEVAUCHE' || x.statut === 'EN_COURS'))
      a.push('<button data-c="' + escA(x.campagne) + '" data-a="' + x.aos + '" onclick="apAnnulePassage(this.dataset.c, +this.dataset.a, true)" title="Ce passage seulement : la campagne continue">Annuler ce passage</button>');
    if (x.source === 'campagne' && !x.passe && x.statut === 'ANNULE')
      a.push('<button data-c="' + escA(x.campagne) + '" data-a="' + x.aos + '" onclick="apAnnulePassage(this.dataset.c, +this.dataset.a, false)">Reprendre ce passage</button>');
    if (x.source !== 'campagne' && !x.passe) a.push(vaBouton(x.catnum, x.aos));
    if (x.campagne) a.push('<button data-c="' + escA(x.campagne) + '" onclick="acApVoir(this.dataset.c)">Ouvrir la campagne</button>');
    h += '<div class="cld-act">' + a.join('') + '</div>';
  } else if (x && x.sorte === 'campagne') {
    h = '<div class="t cld-pt" style="--c:' + calCoul(x) + '"><i></i>🤖 ' + esc(x.titre) + '</div><dl>' + dd('Satellite', esc(x.sat)) + dd('Période', esc(x.periode || calPeriode(x.de, x.a))) +
      dd('État', x.terminee ? '<span class="pastille off">terminée</span>' : x.active ? (CLD.d.maitre ? '<span class="pastille ap-st-PREVU">active</span>' : '<span class="pastille off">active, auto-pilote coupé</span>') : '<span class="pastille off">suspendue</span>') +
      dd('Reçus', x.recus + ' passage' + (x.recus > 1 ? 's' : '') + ', ' + x.images + ' image' + (x.images > 1 ? 's' : '')) + '</dl>' +
      '<div class="cld-act"><button data-c="' + escA(x.id) + '" onclick="acApVoir(this.dataset.c)">Ouvrir la campagne</button></div>';
  } else if (x && x.sorte === 'activite') {
    h = '<div class="t cld-pt" style="--c:' + calCoul(x) + '"><i></i>📡 ' + esc(x.sat || '?') + ' · ' + esc(x.libelle) + '</div><div>' + esc(x.titre) + '</div><dl>' +
      dd('Période', esc(calPeriode(x.de, x.a)) + (x.precision === 'JOURS' ? ' <span class="petit">(journées, horaire à confirmer)</span>' : x.precision === 'INCONNUE' ? ' <span class="petit">(dates non annoncées)</span>' : '')) +
      dd('Campagne', x.campagne ? 'oui' : x.campagneSupprimee ? 'campagne supprimée' : 'aucune') + '</dl><div class="cld-act">' +
      (x.campagne ? '<button data-c="' + escA(x.campagne) + '" onclick="acApVoir(this.dataset.c)">Ouvrir la campagne</button>' :
        (x.type === 'SSTV' || x.type === 'SSDV' || x.type === 'CONTACT') && !x.passe ? '<button data-id="' + escA(x.id) + '" onclick="acAuto(this.dataset.id)">' + (x.campagneSupprimee ? 'Recréer la campagne' : x.type === 'CONTACT' ? 'Auto-pilote sur ce contact' : 'Activer l’auto-pilote') + '</button>' : '') +
      (x.lien ? '<a href="' + escA(x.lien) + '" target="_blank" rel="noopener noreferrer">lien ↗</a>' : '') + '</div>';
  } else if (x && x.sorte === 'agenda') {
    h = '<div class="t">📅 ' + esc(x.titre) + '</div><dl>' + dd('Quand', x.a > x.de ? esc(calPeriode(x.de, x.a)) : esc(calQuand(x.de)) + ' <span class="petit">(' + calZone() + ')</span>') +
      (x.sat ? dd('Satellite', esc(x.sat)) : '') + (x.type ? dd('Type', esc(x.type)) : '') + (x.note ? dd('Note', esc(x.note)) : '') + dd('Rappel', x.actif ? 'actif' : 'coupé') + '</dl>' +
      '<div class="cld-act"><button data-id="' + x.id + '" onclick="rdvEdite(+this.dataset.id)">Modifier</button><button data-id="' + x.id + '" onclick="rdvRetire(+this.dataset.id)">Supprimer</button></div>';
  } else {
    const k = CLD.jour != null ? CLD.jour : calCle(Date.now()), d1 = calPlus(new Date(k), 1).getTime(), l = calItems();
    const ps = l.filter(i => i.sorte === 'passage' && i.aos >= k && i.aos < d1).sort((a, b) => a.aos - b.aos), sp = l.filter(i => i.sorte !== 'passage' && calSur(i, k, d1));
    h = '<div class="t">' + esc(CAL_JOURS[calJs(new Date(k))] + ' ' + calJ(new Date(k)) + ' ' + CAL_MOIS[calM(new Date(k))]) + '</div>' +
      (sp.length ? sp.map(i => calBarre(i, true)).join('') : '') +
      (ps.length ? '<div class="cld-jliste">' + ps.map(i => '<div class="cld-jl">' + calPuce(i) + '<span class="petit">' + esc(i.source === 'campagne' ? '🤖 ' + i.nom : i.choisi ? '📌 programmé' : i.source === 'veille' ? 'mode auto' : '★ favori') +
        (i.statut ? ' · ' + esc(CAL_ST[i.statut] || i.statut) : '') + '</span></div>').join('') + '</div>' : '<div class="petit" style="margin-top:6px">Aucun passage ce jour-là.</div>') +
      '<div class="cld-leg"><span><i style="--c:#3FE0C8"></i>une couleur par satellite</span><span>🤖 campagne</span><span>pointillés : favori</span><span>✓ reçu · ✗ manqué · ⊘ écarté/annulé</span><span>📡 annoncé en ligne</span><span>📅 rendez-vous</span></div>';
  }
  if (c.dataset.h !== h) { c.dataset.h = h; c.innerHTML = h; }
}
/** One pass of a campaign cancelled (or taken again): the campaign itself goes on. */
async function apAnnulePassage(id, aos, on) {
  const j = await post('api/autopilote/annule?id=' + enc(id) + '&aos=' + aos + '&on=' + (on ? 1 : 0));
  if (j && j.ok) annonce(on ? 'Passage annulé : la campagne continue' : 'Passage repris');
  apVu = ''; await apCharge(); if (AP && apEdit === id) apEditePassages(); calCharge(true);
}
setInterval(() => { if (ouverte('agenda') && g('ag-p-cal') && !g('ag-p-cal').hidden) calCharge(); }, 15000);
addEventListener('resize', () => { if (g('ag-p-cal') && !g('ag-p-cal').hidden) calDessine(); });
"""
}

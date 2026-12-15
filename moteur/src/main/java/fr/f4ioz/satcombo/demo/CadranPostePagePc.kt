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
 * The « Poste » tab's **manual dial**: the rig's frequency in large digits (read off the rig), set by typing it
 * (« 145.500 », « 435,61 », kHz or MHz), by the wheel or the arrows over one digit, by a step (10 Hz to 25 kHz), by a
 * band's button, a usual frequency or one of the operator's own memories; the mode; MAIN or SUB on a rig with two
 * receivers. One route, `api/poste/cadran` ([fr.f4ioz.satcombo.station.CadranPoste] holds the rules), the same from
 * another device of the network as on this PC.
 *
 * It never fights the tracking: while the Doppler loop has the rig the dial shows it and offers « Reprendre la main »
 * (the station's own « Maintien »); the loop takes the rig back by itself when a followed pass begins, and the dial
 * says so. Receive side only: no button here keys the rig, and nothing is written while it transmits.
 *
 * On the IC-9700 it also leaves and takes satellite mode again, exchanges MAIN and SUB, and — when a band asked is held
 * by the other receiver — offers the way out (the exchange, or the other receiver moved to the free band) instead of
 * refusing. Each is one click of the operator, never by itself; the dial then says which receiver would transmit.
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object CadranPostePagePc {

    const val STYLE = """
  /* ---------------------------------------------------------------- the manual dial (CadranPostePagePc) */
  .cd { margin:0 !important; padding:10px 14px; display:grid; grid-template-columns:minmax(340px, auto) minmax(280px, 1fr) minmax(230px, .8fr); gap:8px 22px; align-items:start; border-left:4px solid var(--c, var(--rx)); --c:var(--rx); }
  .cd[data-tenue=pilote] { --c:var(--sat); } .cd[data-tenue=main] { --c:var(--warn); } .cd[data-tenue=emission] { --c:var(--tx); }
  .cd[data-tenue=absent], .cd[data-tenue=qo100] { --c:var(--texte-3); }
  .cd-g { display:flex; flex-direction:column; gap:6px; min-width:0; }
  .cd-haut { display:flex; align-items:center; gap:10px; min-height:30px; flex-wrap:wrap; }
  .cd-mode { font-family:var(--mono); font-weight:700; font-size:var(--fs-l); padding:1px 9px; border-radius:var(--r2); background:var(--s3); }
  .cd-lu { font-size:var(--fs-s); color:var(--texte-2); }
  .cd-ecran { display:flex; align-items:baseline; gap:8px; }
  .cd-freq { display:inline-flex; align-items:baseline; font-family:var(--mono); font-size:46px; line-height:54px; font-weight:700; font-variant-numeric:tabular-nums; letter-spacing:0; padding:0 6px; border-radius:var(--r3); background:var(--s2); border:1px solid var(--ligne); cursor:ns-resize; user-select:none; touch-action:manipulation; }
  .cd-freq:focus-visible { outline:2px solid var(--c); outline-offset:2px; }
  .cd-freq .cd-c { display:inline-block; min-width:.62em; text-align:center; border-bottom:3px solid transparent; border-radius:3px; }
  .cd-freq .cd-c:hover { background:color-mix(in srgb, var(--c) 18%, transparent); }
  .cd-freq .cd-c[data-sel] { border-bottom-color:var(--c); background:color-mix(in srgb, var(--c) 12%, transparent); }
  .cd-freq .cd-z { color:var(--texte-3); }
  .cd-freq .cd-p { color:var(--texte-2); min-width:.3em; text-align:center; }
  .cd-freq[data-attente] { border-color:var(--info); }
  .cd-freq[data-vide] { color:var(--texte-3); }
  .cd-unite { font-size:var(--fs-l); color:var(--texte-2); font-weight:700; }
  .cd-dit { position:absolute; width:1px; height:1px; overflow:hidden; clip-path:inset(50%); white-space:nowrap; }
  .cd-saisie { display:flex; gap:6px; align-items:center; margin:0; }
  .cd-saisie input { width:150px; min-height:32px; font-family:var(--mono); }
  .cd-saisie button, .cd-pm button { min-height:32px; }
  .cd-pm { display:inline-flex; gap:4px; } .cd-pm button { min-width:38px; font-weight:800; font-size:var(--fs-l); padding:0 8px; }
  .cd-m, .cd-d { display:flex; flex-direction:column; gap:6px; min-width:0; }
  .cd-rang { display:flex; align-items:center; gap:8px; min-width:0; }
  .cd-rang[hidden] { display:none; }
  .cd-t { flex:none; width:44px; font-size:var(--fs-xs); font-weight:700; letter-spacing:.6px; text-transform:uppercase; color:var(--texte-2); }
  .cd-seg { display:flex; flex-wrap:wrap; gap:4px; min-width:0; }
  .cd-seg button { min-height:30px; padding:2px 10px; border-radius:var(--r2); font-variant-numeric:tabular-nums; }
  .cd-seg button[aria-pressed=true] { background:color-mix(in srgb, var(--c) 22%, transparent); border-color:var(--c); color:var(--texte); }
  #cd-garde { margin-left:auto; min-height:28px; }
  .cd-reperes { display:flex; flex-wrap:wrap; gap:4px; align-content:flex-start; max-height:104px; overflow:auto; padding-right:2px; }
  .cd-r { display:inline-flex; align-items:stretch; border:1px solid var(--ligne); border-radius:20px; background:var(--s3); overflow:hidden; }
  .cd-r button { border:0; background:none; border-radius:0; min-height:28px; padding:2px 10px; font-size:var(--fs-s); }
  .cd-r button:hover { background:color-mix(in srgb, var(--c) 18%, transparent); }
  .cd-r button b { font-family:var(--mono); font-weight:600; color:var(--texte-2); margin-left:6px; }
  .cd-r[data-mem] { border-color:color-mix(in srgb, var(--ok) 60%, var(--ligne)); }
  .cd-r .cd-x { padding:2px 8px; color:var(--texte-2); border-left:1px solid var(--ligne); }
  .cd-tenue { grid-column:1 / -1; display:flex; align-items:center; gap:10px; flex-wrap:wrap; min-height:32px; padding-top:6px; border-top:1px solid var(--ligne); font-size:var(--fs-m); }
  .cd-tenue .cd-pt { width:10px; height:10px; border-radius:50%; background:var(--c); flex:none; }
  .cd-tenue button { min-height:32px; }
  .cd-tenue button[hidden] { display:none; }
  .cd-suite { color:var(--texte-2); font-size:var(--fs-s); }
  .cd-msg { color:var(--warn); font-weight:600; }
  .cd-msg:empty { display:none; }
  #cd-ech, #cd-satb { min-height:30px; padding:2px 10px; }
  #cd-ech[hidden], #cd-satb[hidden] { display:none; }
  #cd-rang-sat { flex-wrap:wrap; row-gap:4px; }
  .cd-sat { font-size:var(--fs-s); white-space:nowrap; } .cd-sat b { font-family:var(--mono); }
  .cd-prop { display:inline-flex; align-items:center; gap:6px; flex-wrap:wrap; font-size:var(--fs-s); }
  .cd-prop:empty, .cd-alerte:empty { display:none; }
  .cd-prop button { min-height:30px; }
  .cd-alerte { flex-basis:100%; color:var(--warn); font-size:var(--fs-s); font-weight:600; }
  @media (max-width:1180px) { .cd { grid-template-columns:minmax(320px, auto) 1fr; } .cd-d { grid-column:1 / -1; } .cd-reperes { max-height:64px; } }
  @media (max-width:760px) {
    .cd { grid-template-columns:1fr; }
    .cd-freq { font-size:34px; line-height:48px; padding:0 2px; } .cd-freq .cd-c { min-width:.72em; }
    .cd-saisie input { flex:1; width:auto; min-height:44px; }
    .cd-saisie button, .cd-pm button, .cd-seg button, .cd-tenue button, .cd-r button, #cd-garde, #cd-ech, #cd-satb, .cd-prop button { min-height:44px; min-width:44px; }
    .cd-rang { align-items:flex-start; } .cd-t { padding-top:13px; }
    .cd-reperes { max-height:none; overflow:visible; }
  }
"""

    const val HTML = """
    <section class="carte cd" id="cd" data-tenue="absent" aria-label="Cadran manuel du poste">
      <div class="cd-g">
        <div class="cd-haut">
          <div class="cd-seg" id="cd-vfo" role="group" aria-label="Récepteur réglé" hidden>
            <button type="button" data-b="main" aria-pressed="true" title="Bande principale : la réception">MAIN</button>
            <button type="button" data-b="sub" aria-pressed="false" title="Bande secondaire (en mode satellite c'est l'émission : SatMe-PC la refuse alors)">SUB</button>
          </div>
          <button type="button" id="cd-ech" hidden title="Échange les bandes de MAIN et de SUB sur le poste (hors mode satellite, c'est MAIN qui émet)">MAIN ⇄ SUB</button>
          <span class="cd-mode" id="cd-mode" title="Mode du poste">—</span>
          <span class="cd-lu" id="cd-lu"></span>
        </div>
        <div class="cd-ecran">
          <div class="cd-freq" id="cd-freq" role="spinbutton" tabindex="0" aria-label="Fréquence du poste, en mégahertz" aria-describedby="cd-aide" data-vide="1"></div>
          <span class="cd-unite">MHz</span>
          <span class="cd-pm"><button type="button" id="cd-moins" aria-label="Descendre d'un cran" title="Descendre d'un cran (flèche bas)">−</button><button type="button" id="cd-plus" aria-label="Monter d'un cran" title="Monter d'un cran (flèche haut)">+</button></span>
        </div>
        <span class="cd-dit" id="cd-dit" aria-live="polite"></span>
        <span class="cd-dit" id="cd-aide">Flèches haut et bas : un cran. Flèches gauche et droite : choisir le chiffre. Un chiffre tapé ou Entrée : saisir la fréquence.</span>
        <form class="cd-saisie" id="cd-saisie" autocomplete="off">
          <input type="text" id="cd-entree" inputmode="decimal" enterkeyhint="go" maxlength="24" placeholder="145.500 ou 435,61" aria-label="Saisir une fréquence (MHz, ou avec kHz)">
          <button type="submit" class="primaire">Aller</button>
        </form>
      </div>
      <div class="cd-m">
        <div class="cd-rang"><span class="cd-t">Pas</span><div class="cd-seg" id="cd-pas" role="group" aria-label="Pas du cadran"></div></div>
        <div class="cd-rang" id="cd-rang-bandes"><span class="cd-t">Bande</span><div class="cd-seg" id="cd-bandes" role="group" aria-label="Bandes du poste"></div></div>
        <div class="cd-rang" id="cd-rang-modes"><span class="cd-t">Mode</span><div class="cd-seg" id="cd-modes" role="group" aria-label="Mode du poste"></div></div>
        <div class="cd-rang" id="cd-rang-sat" hidden><span class="cd-t">Sat.</span><span class="cd-sat" id="cd-sat" role="status"></span>
          <button type="button" id="cd-satb" hidden></button><span class="cd-suite" id="cd-emet"></span></div>
      </div>
      <div class="cd-d">
        <div class="cd-rang"><span class="cd-t" style="width:auto">Mémoires et fréquences usuelles</span>
          <button type="button" id="cd-garde" title="Garder la fréquence et le mode affichés sous un nom">＋ Garder</button></div>
        <div class="cd-reperes" id="cd-reperes" tabindex="-1"></div>
      </div>
      <div class="cd-tenue">
        <i class="cd-pt" aria-hidden="true"></i>
        <span id="cd-phrase" role="status"></span>
        <button type="button" id="cd-main" hidden></button>
        <button type="button" class="drc-bouton" aria-pressed="false" onclick="drcBascule()" title="Travailler en terrestre avec le poste (CW, FT4/FT8, APRS) : SatMe-PC ne pilote plus le poste pour un satellite et ne le reprend pas tout seul au prochain passage">Direct (sans satellite)</button>
        <span class="cd-suite" id="cd-suite"></span>
        <span class="cd-msg" id="cd-msg" role="alert"></span>
        <span class="cd-prop" id="cd-prop" role="group" aria-label="Manœuvres proposées"></span>
        <span class="cd-alerte" id="cd-alerte" role="status"></span>
      </div>
    </section>
"""

    const val SCRIPT = """
// ---- CadranPostePagePc.SCRIPT ----
/** E: the server's last word; bande: main or sub; inc: the increment in use (a step of the grid, or one digit's weight). */
const CD = { E: null, bande: 'main', inc: { pas: 1000 }, cible: null, de: null, crans: '', envoi: false, minuteur: 0, tempo: 0, calme: 0, msgMs: 0, vu: {}, prop: null, fait: '', faitMs: 0, origine: '' };
const CD_POIDS = [1e9, 1e8, 1e7, 1e6, 1e5, 1e4, 1e3, 100, 10];
try { const p = Number(localStorage.getItem('cd-pas')); if (p > 0) CD.inc = { pas: p }; } catch (x) {}
function cdEsc(t) { return String(t == null ? '' : t).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/** « 145.500.00 »: megahertz, kilohertz, tens of hertz. */
function cdTexte(hz) { const v = Math.round(hz / 10); const m = Math.floor(v / 1e5), r = String(v % 1e5).padStart(5, '0'); return m + '.' + r.slice(0, 3) + '.' + r.slice(3); }
function cdPasTexte(p) { return p >= 1000 ? String(p / 1000).replace('.', ',') + ' kHz' : p + ' Hz'; }
/** The same two rules as CadranPoste.pas and CadranPoste.chiffre (the server applies them again, notch by notch). */
function cdCran(hz, sens) {
  if (CD.inc.chiffre) return Math.max(0, hz + sens * CD.inc.chiffre);
  const p = CD.inc.pas, bas = Math.floor(hz / p) * p;
  return Math.max(0, sens > 0 ? bas + p : (bas === hz ? hz - p : bas));
}
/** The frequency of the receiver shown: the target while a tuning is on its way, else what the rig said. */
function cdHz() {
  if (CD.cible != null) return CD.cible;
  const E = CD.E; if (!E) return null;
  return CD.bande === 'sub' ? (E.sub && E.sub.hz != null ? E.sub.hz : null) : E.hz;
}
function cdModeActuel() { const E = CD.E; if (!E) return null; return CD.bande === 'sub' ? (E.sub ? E.sub.mode : null) : E.mode; }
function cdDessineFreq() {
  const f = g('cd-freq'), hz = cdHz();
  if (hz == null) {
    if (!f.dataset.vide) { f.dataset.vide = '1'; f.innerHTML = '<span class="cd-c cd-z">—</span>'; f.removeAttribute('aria-valuenow'); f.setAttribute('aria-valuetext', 'fréquence inconnue'); }
    return;
  }
  const cle = hz + '|' + (CD.inc.chiffre || 0);
  if (f.dataset.cle === cle && !f.dataset.vide) return;
  f.dataset.cle = cle; delete f.dataset.vide;
  const v = Math.round(hz / 10);
  let h = '', vide = true;
  CD_POIDS.forEach(function (p, i) {
    const c = Math.floor(v * 10 / p) % 10;
    if (p === 1e9 && c === 0 && CD.inc.chiffre !== 1e9) return;   // the gigahertz digit only when it is used
    if (c !== 0 || p <= 1e6) vide = false;
    h += '<span class="cd-c' + (vide ? ' cd-z' : '') + '" data-p="' + p + '"' + (CD.inc.chiffre === p ? ' data-sel="1"' : '') + '>' + c + '</span>';
    if (p === 1e6 || p === 1e3) h += '<span class="cd-p">.</span>';
  });
  f.innerHTML = h;
  f.setAttribute('aria-valuenow', String(hz));
  f.setAttribute('aria-valuetext', cdTexte(hz) + ' mégahertz');
}
/** Said to a screen reader once the dial has stopped moving, never at each notch. */
function cdDis() {
  clearTimeout(CD.tempoDit);
  CD.tempoDit = setTimeout(function () {
    const hz = cdHz(), m = cdModeActuel();
    const t = hz == null ? '' : cdTexte(hz).replace('.', ',') + ' mégahertz' + (m ? ', ' + m : '');
    if (g('cd-dit').textContent !== t) g('cd-dit').textContent = t;
  }, 700);
}
function cdMsg(t) { g('cd-msg').textContent = t || ''; CD.msgMs = t ? Date.now() : 0; }
function cdSegments(id, cle, html) { if (CD.vu[id] !== cle) { CD.vu[id] = cle; g(id).innerHTML = html; } }
function cdRend() {
  const E = CD.E; if (!E) return;
  const c = g('cd');
  if (c.dataset.tenue !== E.tenue) c.dataset.tenue = E.tenue;
  g('cd-vfo').hidden = !E.deux;
  if (!E.deux && CD.bande !== 'main') CD.bande = 'main';
  g('cd-vfo').querySelectorAll('button').forEach(function (b) { b.setAttribute('aria-pressed', String(b.dataset.b === CD.bande)); });
  const mode = cdModeActuel();
  txt('cd-mode', mode || '—');
  txt('cd-lu', !E.connecte ? '' : CD.bande === 'sub' ? (E.sub ? 'SUB : relu après le dernier réglage' : 'SUB : pas encore lu, saisis une fréquence') :
    (E.tenue === 'pilote' ? 'réglé par SatMe-PC' : E.lu ? 'lu sur le poste' : (E.hz != null ? 'dernier réglage (ce poste ne se relit pas hors suivi)' : 'pas encore lu')) + (E.modeSatellite ? ' · mode satellite' : ''));
  if (g('cd-freq').dataset.attente && CD.cible == null) delete g('cd-freq').dataset.attente;
  cdDessineFreq(); cdDis();
  cdSegments('cd-pas', E.pas.join() + '|' + (CD.inc.pas || 0), E.pas.map(function (p) {
    return '<button type="button" data-pas="' + p + '" aria-pressed="' + (CD.inc.pas === p) + '">' + cdPasTexte(p) + '</button>';
  }).join(''));
  const actif = CD.bande === 'main' ? E.bandeActive : null;
  g('cd-rang-bandes').hidden = !E.bandes.length;
  cdSegments('cd-bandes', JSON.stringify(E.bandes) + actif, E.bandes.map(function (b, i) {
    return '<button type="button" data-bd="' + i + '" aria-pressed="' + (b.nom === actif) + '">' + cdEsc(b.nom) + '</button>';
  }).join(''));
  g('cd-rang-modes').hidden = !E.modes.length;
  cdSegments('cd-modes', E.modes.join() + '|' + mode, E.modes.map(function (m) {
    return '<button type="button" data-md="' + m + '" aria-pressed="' + (m === mode) + '">' + m + '</button>';
  }).join(''));
  const puce = function (r, i, mem) {
    return '<span class="cd-r"' + (mem ? ' data-mem="1"' : '') + '><button type="button" data-rp="' + (mem ? 'm' : 'u') + i + '" title="' + cdEsc(r.quoi || r.nom) + ' : ' + mhz(r.hz) + ' MHz' + (r.mode ? ' ' + r.mode : '') + '">' +
      cdEsc(r.nom) + '<b>' + mhz(r.hz) + '</b></button>' + (mem ? '<button type="button" class="cd-x" data-ox="' + i + '" aria-label="Retirer la mémoire ' + cdEsc(r.nom) + '" title="Retirer cette mémoire">×</button>' : '') + '</span>';
  };
  cdSegments('cd-reperes', JSON.stringify([E.memoires, E.usuelles]), E.memoires.map(function (r, i) { return puce(r, i, true); }).join('') + E.usuelles.map(function (r, i) { return puce(r, i, false); }).join(''));
  // MAIN ⇄ SUB, satellite mode, and which receiver would transmit (a rig with two receivers).
  g('cd-ech').hidden = !E.deux; g('cd-rang-sat').hidden = !E.deux;
  if (E.deux) {
    const sat = E.modeSatellite;
    txt('cd-sat', 'Mode satellite : ' + (E.tenue === 'pilote' ? 'réglé par le pilote' : sat == null ? 'pas encore lu' : sat ? 'oui' : 'non'));
    const sb = g('cd-satb');
    sb.hidden = sat == null || E.tenue === 'pilote';
    if (!sb.hidden) {
      txt('cd-satb', sat ? 'Quitter le mode satellite' : 'Reprendre le mode satellite');
      sb.title = sat ? 'Hors mode satellite, MAIN reçoit et émet. SatMe-PC remet le mode satellite tout seul dès que le pilote reprend le poste (au prochain passage suivi).' : 'En mode satellite, MAIN est la descente et SUB la montée (l’émission).';
    }
    let em = '';
    if (E.emettrait && E.tenue !== 'pilote') {
      const sub = E.emettrait === 'SUB', hzE = sub ? (E.sub ? E.sub.hz : null) : E.hz, bdE = sub ? (E.sub ? E.sub.bande : null) : E.bandeActive;
      em = 'Émettrait : ' + E.emettrait + (bdE ? ' (' + bdE + (hzE != null ? ', ' + mhz(hzE) + ' MHz' : '') + ')' : sub ? ' (la montée)' : '') + '.' +
        (sat === false ? ' Le pilote remet le mode satellite tout seul au prochain passage suivi.' : '');
    }
    // What the guard before a satellite transmission knows of the rig (verified, not verified); its refusal is the warning below.
    if (E.garde && !E.alerte) em = (em ? em + ' ' : '') + E.garde;
    txt('cd-emet', em);
  }
  txt('cd-alerte', E.deux && E.alerte ? E.alerte : '');
  if (CD.fait && Date.now() - CD.faitMs > 20000) CD.fait = '';
  const pr = CD.prop;
  cdSegments('cd-prop', JSON.stringify([pr, CD.fait]), pr ? cdEsc(pr.pourquoi) + ' ' + pr.liste.map(function (x, i) {
    return '<button type="button" data-pm="' + i + '"' + (i === 0 ? ' class="primaire"' : '') + '>' + cdEsc(x.texte) + '</button>';
  }).join('') : cdEsc(CD.fait));
  txt('cd-phrase', E.phrase);
  const b = g('cd-main');
  // In direct mode the way out is its own button (« Quitter le mode direct », which gives the hand back to the pilot).
  b.hidden = !(E.peutReprendre || E.tenue === 'main') || !!E.direct;
  if (!b.hidden) {
    txt('cd-main', E.tenue === 'main' ? 'Rendre la main au pilote' : 'Reprendre la main');
    b.className = E.tenue === 'main' ? '' : 'primaire';
    b.title = E.tenue === 'main' ? 'Le pilotage Doppler reprend tout de suite' : 'Met le pilotage Doppler en pause (« Maintien ») : le cadran règle alors le poste';
  }
  const p = E.prochain;
  let suite = '';
  if (E.tenue === 'main' && E.direct) suite = 'Le mode direct reste jusqu’à ce que tu le quittes' + (p ? ' ; SatMe-PC préviendra du passage de ' + p.nom + ' (AOS ' + hm(p.aos) + ') sans reprendre le poste.' : '.');
  else if (E.tenue === 'main') suite = E.mainAuto ? (p ? 'Le pilote reprendra tout seul pour le passage de ' + p.nom + ' (préparation à ' + hm(p.debut) + ', AOS ' + hm(p.aos) + ').' : 'Le pilote reprendra tout seul au prochain passage suivi.') :
    'Maintien posé par son bouton : il reste jusqu’à ce que tu rendes la main.';
  else if (E.tenue === 'libre' && p) suite = 'SatMe-PC reprendra le poste pour le passage de ' + p.nom + ' (préparation à ' + hm(p.debut) + ').';
  else if (E.tenue === 'libre' || E.tenue === 'main') suite = '';
  if (E.annonce && E.tenue !== 'main') suite = E.annonce + (suite ? ' ' + suite : '');
  txt('cd-suite', suite);
  if (CD.msgMs && Date.now() - CD.msgMs > 9000) cdMsg('');
}
function cdRecoit(r) {
  if (!r || !r.pas) return false;
  CD.E = r;
  cdRend();
  return true;
}
function cdCharge() {
  if (CD.envoi || CD.crans || Date.now() < CD.calme) return;
  fetch('api/poste/cadran').then(function (r) { return r.json(); }).then(function (r) { if (!CD.envoi && !CD.crans) cdRecoit(r); }).catch(function () {});
}
function cdOuvre() {
  cdCharge();
  if (!CD.minuteur) CD.minuteur = setInterval(function () { if (!document.hidden && !g('v-poste').hidden) cdCharge(); }, 1000);
}
/** One gesture to the server; its answer is the new state, a refusal is said in its own words. */
function cdGeste(q) {
  CD.envoi = true; CD.prop = null;
  return fetch('api/poste/cadran?' + q + '&bande=' + CD.bande, { method: 'POST', headers: { 'X-SatMe-Geste': 'clic' } }).then(function (r) { return r.json(); }).then(function (r) {
    CD.envoi = false; CD.calme = Date.now() + 500;
    if (!CD.crans) CD.cible = null;
    // A band the other receiver holds: the ways out are offered (nothing is done before a click on one of them).
    if (r && r.ok === false && r.refus === 'manoeuvre' && r.propositions && r.propositions.length) {
      CD.prop = { pourquoi: r.erreur, pour: r.pour, demande: r.demande || {}, origine: CD.origine, bande: CD.bande, liste: r.propositions };
      CD.fait = ''; cdMsg('');
    }
    else if (r && r.ok === false) cdMsg(msgRaison(r)); else cdMsg('');
    if (r && r.fait) { CD.fait = r.fait; CD.faitMs = Date.now(); }
    if (r && r.ok !== false && r.regle && r.regle.bande === 'MAIN' && r.bandeActive && r.regle.hz) { try { localStorage.setItem('cd-b-' + r.bandeActive, JSON.stringify({ hz: r.regle.hz, mode: r.regle.mode || '' })); } catch (x) {} }
    if (!cdRecoit(r)) cdRend();
    if (CD.crans) cdPart();
    return r;
  }).catch(function () { CD.envoi = false; CD.cible = null; CD.crans = ''; cdMsg('pas de réponse de SatMe-PC'); cdRend(); return null; });
}
/** May a tuning leave? Said at once when not (the server refuses all the same). */
function cdLibre() {
  const E = CD.E; if (!E) return false;
  if (E.tenue === 'libre' || E.tenue === 'main') return true;
  cdMsg(E.tenue === 'pilote' ? '« Reprendre la main » d’abord : ' + E.phrase : E.phrase);
  if (!g('cd-main').hidden) g('cd-main').focus();
  return false;
}
/** The notches turned since the last sending leave together, once the wheel rests for a moment. */
function cdPart() {
  clearTimeout(CD.tempo);
  CD.tempo = setTimeout(function () {
    if (CD.envoi || !CD.crans) return;
    const q = 'a=regle&de=' + CD.de + '&crans=' + CD.crans + (CD.inc.chiffre ? '&chiffre=' + CD.inc.chiffre : '&pas=' + CD.inc.pas);
    CD.crans = ''; CD.de = null;
    cdGeste(q);
  }, 140);
}
function cdTourne(sens) {
  if (!cdLibre()) return;
  const hz = cdHz();
  if (hz == null) { cdMsg('fréquence pas encore lue : saisis-la ou choisis une bande'); return; }
  if (CD.crans.length >= 60) return;
  if (!CD.crans) CD.de = hz;
  CD.crans += sens > 0 ? 'p' : 'm';
  CD.cible = cdCran(hz, sens);
  g('cd-freq').dataset.attente = '1';
  cdDessineFreq(); cdDis(); cdPart();
}
function cdIncrement(inc) {
  // A burst of notches leaves with the increment it was turned with.
  if (CD.crans && !CD.envoi) { clearTimeout(CD.tempo); const q = 'a=regle&de=' + CD.de + '&crans=' + CD.crans + (CD.inc.chiffre ? '&chiffre=' + CD.inc.chiffre : '&pas=' + CD.inc.pas); CD.crans = ''; CD.de = null; cdGeste(q); }
  CD.inc = inc;
  if (inc.pas) { try { localStorage.setItem('cd-pas', String(inc.pas)); } catch (x) {} }
  delete CD.vu['cd-pas'];
  cdRend();
}
function cdVa(hz, mode, origine) {
  if (!cdLibre()) return;
  CD.origine = origine || '';
  CD.crans = ''; CD.de = null; clearTimeout(CD.tempo);
  CD.cible = hz; g('cd-freq').dataset.attente = '1'; cdDessineFreq();
  return cdGeste('a=regle&hz=' + hz + (mode ? '&mode=' + encodeURIComponent(mode) : ''));
}
(function () {
  const f = g('cd-freq');
  f.addEventListener('wheel', function (ev) {
    if (!ev.deltaY) return;
    ev.preventDefault();
    const c = ev.target.closest('.cd-c[data-p]');
    if (c && CD.inc.chiffre !== Number(c.dataset.p)) cdIncrement({ chiffre: Number(c.dataset.p) });
    cdTourne(ev.deltaY < 0 ? 1 : -1);
  }, { passive: false });
  f.addEventListener('click', function (ev) {
    const c = ev.target.closest('.cd-c[data-p]');
    if (c) cdIncrement({ chiffre: Number(c.dataset.p) });
    f.focus();
  });
  f.addEventListener('keydown', function (ev) {
    if (ev.ctrlKey || ev.metaKey || ev.altKey) return;
    const k = ev.key;
    if (k === 'ArrowUp' || k === 'ArrowDown') { ev.preventDefault(); cdTourne(k === 'ArrowUp' ? 1 : -1); }
    else if (k === 'ArrowLeft' || k === 'ArrowRight') {
      ev.preventDefault();
      const i = CD.inc.chiffre ? CD_POIDS.indexOf(CD.inc.chiffre) : (k === 'ArrowLeft' ? CD_POIDS.length : 2);
      const hz = cdHz() || 0, haut = hz >= 1e9 ? 0 : 1;
      cdIncrement({ chiffre: CD_POIDS[Math.max(haut, Math.min(CD_POIDS.length - 1, i + (k === 'ArrowLeft' ? -1 : 1)))] });
    }
    else if (k === 'Enter' || /^[0-9]$/.test(k)) { ev.preventDefault(); const e = g('cd-entree'); e.value = k === 'Enter' ? '' : k; e.focus(); }
    else if (k === 'Escape' && CD.inc.chiffre) { ev.preventDefault(); let p = 1000; try { p = Number(localStorage.getItem('cd-pas')) || 1000; } catch (x) {} cdIncrement({ pas: p }); }
  });
  g('cd-plus').addEventListener('click', function () { cdTourne(1); });
  g('cd-moins').addEventListener('click', function () { cdTourne(-1); });
  g('cd-saisie').addEventListener('submit', function (ev) {
    ev.preventDefault();
    const e = g('cd-entree'), v = e.value.trim();
    if (!v) { f.focus(); return; }
    if (!cdLibre()) return;
    CD.crans = ''; CD.de = null; clearTimeout(CD.tempo); CD.origine = '';
    cdGeste('a=regle&saisie=' + encodeURIComponent(v)).then(function (r) { if (r && r.ok !== false) { e.value = ''; f.focus(); } else e.select(); });
  });
  g('cd-entree').addEventListener('keydown', function (ev) { if (ev.key === 'Escape') { ev.preventDefault(); ev.target.value = ''; f.focus(); } });
  g('cd-pas').addEventListener('click', function (ev) { const b = ev.target.closest('[data-pas]'); if (b) cdIncrement({ pas: Number(b.dataset.pas) }); });
  g('cd-vfo').addEventListener('click', function (ev) {
    const b = ev.target.closest('[data-b]'); if (!b || CD.crans || CD.envoi) return;
    CD.bande = b.dataset.b; CD.cible = null; CD.prop = null; cdMsg(''); cdRend();
  });
  g('cd-bandes').addEventListener('click', function (ev) {
    const b = ev.target.closest('[data-bd]'); if (!b || !CD.E) return;
    const r = CD.E.bandes[Number(b.dataset.bd)]; if (!r) return;
    // Back where the operator last was on that band (kept on this browser), else the band's meeting point.
    let la = null; try { la = JSON.parse(localStorage.getItem('cd-b-' + r.nom) || 'null'); } catch (x) {}
    if (la && la.hz > 0 && CD.bande === 'main') cdVa(la.hz, CD.E.modes.indexOf(la.mode) >= 0 ? la.mode : '', 'bande'); else cdVa(r.hz, r.mode, 'bande');
  });
  g('cd-modes').addEventListener('click', function (ev) {
    const b = ev.target.closest('[data-md]'); if (!b || !cdLibre()) return;
    cdGeste('a=regle&mode=' + encodeURIComponent(b.dataset.md));
  });
  g('cd-reperes').addEventListener('click', function (ev) {
    const x = ev.target.closest('[data-ox]'), b = ev.target.closest('[data-rp]');
    if (!CD.E) return;
    if (x) { const m = CD.E.memoires[Number(x.dataset.ox)]; if (m) cdGeste('a=oublie&nom=' + encodeURIComponent(m.nom)); return; }
    if (!b) return;
    const r = (b.dataset.rp.charAt(0) === 'm' ? CD.E.memoires : CD.E.usuelles)[Number(b.dataset.rp.slice(1))];
    if (r) cdVa(r.hz, r.mode);
  });
  g('cd-garde').addEventListener('click', function () {
    const hz = cdHz(), m = cdModeActuel() || '';
    if (hz == null) { cdMsg('pas de fréquence à garder : le cadran n’a pas encore lu le poste'); return; }
    msgSaisie('Nom de la mémoire pour ' + cdTexte(hz) + ' MHz' + (m ? ' ' + m : '') + ' :', '').then(function (nom) {
      if (nom == null || !String(nom).trim()) return;
      cdGeste('a=memoire&nom=' + encodeURIComponent(String(nom).trim()) + '&hz=' + hz + '&mode=' + encodeURIComponent(m));
    });
  });
  // The three gestures on the two receivers: one click each, refused in words while the loop drives or the rig transmits.
  g('cd-ech').addEventListener('click', function () { if (cdLibre()) cdGeste('a=echange'); });
  g('cd-satb').addEventListener('click', function () { if (CD.E && cdLibre()) cdGeste('a=satellite&on=' + (CD.E.modeSatellite ? '0' : '1')); });
  g('cd-prop').addEventListener('click', function (ev) {
    const b = ev.target.closest('[data-pm]'), p = CD.prop; if (!b || !p || !cdLibre()) return;
    const x = p.liste[Number(b.dataset.pm)]; if (!x) return;
    CD.bande = p.bande;
    // A band's button asks for the band alone (each band keeps what the rig had there); a frequency typed or a memory is tuned after.
    cdGeste('a=manoeuvre&m=' + x.m + '&pour=' + encodeURIComponent(p.pour) + (p.origine === 'bande' ? '&origine=bande' :
      (p.demande.hz ? '&hz=' + p.demande.hz : '') + (p.demande.mode ? '&mode=' + encodeURIComponent(p.demande.mode) : '')));
  });
  g('cd-main').addEventListener('click', function () {
    if (!CD.E) return;
    cdGeste('a=main&on=' + (CD.E.tenue === 'main' ? '0' : '1'));
  });
})();
"""
}

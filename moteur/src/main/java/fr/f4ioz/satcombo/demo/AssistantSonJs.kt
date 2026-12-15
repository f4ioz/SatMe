/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

/**
 * « Configurer le son… »: the window in five steps (rig and card, listening, the rig's menus, transmit, summary) and the
 * « Menus du poste » block of Réglages › Poste › Son du poste. The menus are only READ (DATA MOD, USB MOD Level, as the
 * FT8/FT4 transmit card already reads them): SatMe never changes a menu of the rig. The « Régler le niveau » button is the
 * card's own call (`regleNiveau=1`, same guards), started only by the operator's click, never by this window by itself. The setting takes the
 * rig for its duration (data mode, tone, PTT, then everything put back) and is FOLLOWED here step by step, with a big STOP.
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object AssistantSonJs {

    const val CSS = """
  /* ---------------------------------------------------------------- « Configurer le son… » (AssistantSonJs) */
  #ason-dlg { width:min(660px,96vw); max-height:min(88vh,760px); padding:14px 16px; }
  #ason-dlg[open] { display:flex; flex-direction:column; gap:8px; }
  #ason-dlg .ason-tete { display:flex; align-items:center; gap:8px; margin:0; }
  #ason-dlg .ason-tete b { font-size:var(--fs-l, 16px); }
  .ason-pas { display:flex; gap:6px; margin:0; padding:0; list-style:none; }
  .ason-pas li { flex:1; height:5px; border-radius:3px; background:var(--s3, rgba(128,128,128,.3)); }
  .ason-pas li.fait { background:var(--ok, #3fbf7f); } .ason-pas li.ici { background:var(--rx, #3fe0c8); }
  #ason-corps { flex:1 1 auto; min-height:0; overflow:auto; padding:2px 2px 4px; }
  #ason-corps h4 { margin:2px 0 6px; font-size:var(--fs-m, 14px); }
  #ason-corps p { margin:4px 0; font-size:var(--fs-s, 13px); color:var(--texte-2, inherit); }
  .ason-pied { display:flex; gap:8px; align-items:center; flex-wrap:wrap; margin:0; }
  .ason-pied .esp { flex:1; }
  .ason-pt { display:flex; gap:8px; align-items:baseline; margin:5px 0; padding:4px 8px; border-left:3px solid var(--ligne-forte, #556); border-radius:3px; font-size:var(--fs-s, 13px); }
  .ason-pt.ok { border-left-color:var(--ok, #3fbf7f); } .ason-pt.ambre { border-left-color:var(--ambre, #e8a317); }
  .ason-pt .ason-m { flex:none; font-weight:800; width:1.2em; } .ason-pt.ok .ason-m { color:var(--ok, #3fbf7f); } .ason-pt.ambre .ason-m { color:var(--ambre, #e8a317); }
  .ason-pt .ason-n { flex:none; min-width:130px; font-weight:700; }
  .ason-pt .ason-t { flex:1; min-width:0; }
  #sp-regle { margin-top:8px; }
  .ason-suivi { margin:6px 0; padding:8px 10px; border:1px solid var(--ligne-forte, #556); border-radius:var(--r3, 10px); font-size:var(--fs-s, 13px); }
  .ason-suivi .ason-e { margin:2px 0; } .ason-suivi .ason-e.ok { color:var(--ok, #3fbf7f); }
  .ason-suivi .ason-barre { display:flex; align-items:center; gap:8px; margin:4px 0; }
  .ason-suivi .ason-barre > span:first-child { flex:none; width:96px; }
  .ason-suivi .ason-barre .hs-niv-g { flex:1; }
  .ason-suivi .ason-res { margin-top:6px; font-weight:700; } .ason-suivi .ason-res.ambre { color:var(--ambre, #e8a317); } .ason-suivi .ason-res.ok { color:var(--ok, #3fbf7f); }
  .ason-suivi .ason-stop { display:block; width:100%; margin-top:8px; padding:14px 10px; font-size:20px; font-weight:800; letter-spacing:.5px; cursor:pointer; border-radius:10px; border:3px solid var(--tx, #e5484d); background:var(--tx, #e5484d); color:#fff; }
  #sp-menus-poste { margin-top:8px; }
  #sp-menus-poste .ason-t0 { font-size:var(--fs-s, 13px); font-weight:700; }
  .ason-lien { font-size:var(--fs-s, 12px); }
  #ason-offre { position:fixed; right:16px; bottom:34px; z-index:60; max-width:min(380px, calc(100vw - 32px)); padding:10px 12px; border:1px solid var(--ligne-forte, #556); border-radius:var(--r3, 10px); background:var(--s2, #1b2530); box-shadow:var(--ombre-pop, 0 6px 20px rgba(0,0,0,.4)); font-size:var(--fs-s, 13px); }
  #ason-offre .ligne { margin-top:6px; }
  @media (max-width:700px) {
    #ason-dlg { width:100vw; max-width:100vw; max-height:100vh; border-radius:0; }
    .ason-pt { flex-wrap:wrap; } .ason-pt .ason-n { min-width:0; width:calc(100% - 2em); }
    .ason-pied button { flex:1 1 40%; }
  }
"""

    const val HTML = """
<dialog id="ason-dlg" class="dlg-mt" aria-labelledby="ason-t" onclose="asonFermee()">
  <div class="ason-tete"><b id="ason-t">Configurer le son</b><span class="petit" id="ason-n"></span><button class="discret" style="margin-left:auto" onclick="asonFerme()" aria-label="Fermer">✕</button></div>
  <ol class="ason-pas" id="ason-pas" aria-hidden="true"><li></li><li></li><li></li><li></li><li></li></ol>
  <div id="ason-corps"></div>
  <div class="ason-pied"><button id="ason-prec" onclick="asonVa(-1)">Précédent</button><span class="esp"></span>
    <button id="ason-suiv" class="primaire" onclick="asonVa(1)">Suivant</button><button id="ason-fin" onclick="asonFerme()">Fermer</button></div>
</dialog>
<div id="ason-offre" role="dialog" aria-label="Configurer le son" hidden>
  <div><b>Le son du poste n’est pas encore réglé.</b> Un assistant en cinq étapes vérifie la carte, l’écoute et les menus du poste.</div>
  <div class="ligne"><button class="primaire" onclick="asonOffreOk()">Configurer le son…</button><button class="discret" onclick="asonOffreTard()">Plus tard</button></div>
</div>
"""

    const val CODE = """
// ------------------------------------------------------------------ « Configurer le son… »: read only, the operator's clicks only
var ASON = { n: 0, am: null, ecoute: '', passe: false, vu: '' };
function asonLs(k, v) { try { if (v === undefined) return localStorage.getItem(k); localStorage.setItem(k, v); } catch (x) {} return null; }
var ASON_DATA = ['MIC', 'ACC', 'MIC,ACC', 'USB', 'MIC,USB', 'LAN'];
function asonIc9700() { return !!(PX && PX.ok && !PX.absent && (/9700/.test(String(PX.modele || '')) || PX.poste)); }
function asonCartePoste() { return S && S.cartes ? S.cartes.find(function (c) { return c.poste; }) || null : null; }
/** What the rig's menus say (the card's own reading, X.menusPoste): the points, green when right, amber with the exact instruction. */
function asonMenus() {
  var X = ASON.am || F8TX || {}, M = X.menusPoste || null, r = [];
  if (!M || !M.lus) return [{ nom: 'Menus du poste', etat: 'inconnu', texte: 'pas encore lus (le poste doit répondre en CAT ; lecture seule ; seul USB MOD Level peut être mis à 50 %, sur ton clic).' }];
  var av = String(M.avertissement || ''), d = M.dataMod, u = M.usbModLevel;
  if (d === null || d === undefined) r.push({ nom: 'DATA MOD', etat: 'inconnu', texte: 'pas lu.' });
  else {
    var nom = ASON_DATA[d] || String(d), attendu = /il faut LAN/.test(av) ? 'LAN' : 'USB';
    if (/DATA MOD/.test(av)) r.push({ nom: 'DATA MOD', etat: 'ambre', texte: 'DATA MOD sur ' + nom + ' : mets ' + attendu + ' (MENU › SET › Connectors › MOD Input › DATA MOD).' });
    else r.push({ nom: 'DATA MOD', etat: 'ok', texte: nom + ' ✓' });
  }
  if (u === null || u === undefined) r.push({ nom: 'USB MOD Level', etat: 'inconnu', texte: 'pas lu.' });
  else {
    var p = Math.round(u * 100 / 255), bas = u <= 13 && d !== 5;
    if (bas) r.push({ nom: 'USB MOD Level', etat: 'ambre', texte: 'USB MOD Level à ' + p + ' % : mets 50 % (MENU › SET › Connectors › MOD Input › USB MOD Level).' });
    else r.push({ nom: 'USB MOD Level', etat: 'ok', texte: p + ' % ✓' });
  }
  // Output Select of the link in use (USB AF/IF Output, or LAN AF/IF Output): 0 = AF, 1 = IF; compared with SatMe's own choice (Son du poste).
  var o = M.sortieSon, lien = M.sortieSonReseau ? 'LAN' : 'USB';
  if (o !== null && o !== undefined) {
    var envoie = o === 1 ? 'FI' : 'AF', voulu = null;
    try { if (typeof IR !== 'undefined' && IR && !IR.absent) voulu = IR.fiChoisie ? 'FI' : 'AF'; } catch (x) {}
    var chemin = 'MENU › SET › Connectors › ' + lien + ' AF/IF Output › Output Select';
    if (voulu && voulu !== envoie) r.push({ nom: lien + ' Output Select', etat: 'ambre', texte: 'le poste envoie ' + envoie + ' : ' + chemin + ' : ' + (voulu === 'FI' ? 'IF' : 'AF') + '.' });
    else r.push({ nom: lien + ' Output Select', etat: 'ok', texte: (o === 1 ? 'IF' : 'AF') + ' ✓' });
  }
  return r;
}
function asonPoint(p) {
  return '<div class="ason-pt ' + (p.etat === 'ok' ? 'ok' : p.etat === 'ambre' ? 'ambre' : '') + '"><span class="ason-m">' + (p.etat === 'ok' ? '✓' : p.etat === 'ambre' ? '⚠' : '·') + '</span>' +
    '<span class="ason-n">' + esc(p.nom) + '</span><span class="ason-t">' + esc(p.texte) + '</span></div>';
}
/** Réglages › Poste › Son du poste: the same points, in the place kept for them. */
function asonBloc() {
  asonRegleBloc();
  var b = g('sp-menus-poste'); if (!b) return;
  var k = g('sp-carte');
  if (!k || k.hidden || !asonIc9700()) { b.hidden = true; return; }
  var pts = asonMenus(), seul = pts.length === 1 && pts[0].etat === 'inconnu';
  var h = '<div class="ason-t0">Menus du poste <span class="petit">(lus ; seul USB MOD Level, sur ton clic)</span></div>' + (seul ? '<div class="petit">' + esc(pts[0].texte.charAt(0).toUpperCase() + pts[0].texte.slice(1)) + '</div>' : pts.map(asonPoint).join(''));
  if (b.dataset.h !== h) { b.dataset.h = h; b.innerHTML = h; }
  b.hidden = false;
}
/** The setting's progress, step by step (the server's own list), the meters, the result, and the big STOP while it runs. */
function asonSuivi(R, err) {
  R = R || {}; var e = R.etapes || [], h = '';
  if (!e.length && !R.actif && !err && !R.message) return '';
  var actif = !!R.actif || !!R.remise;
  e.forEach(function (x, i) {
    var fait = /✓/.test(x) || (i < e.length - 1 && String(x).slice(-1) !== '…');
    h += '<div class="ason-e ' + (fait ? 'ok' : '') + '">' + (fait ? '✓ ' : '▸ ') + esc(String(x).replace(/\s*✓/, '')) + '</div>';
  });
  if (R.phase === 'emission') {
    var alc = R.alcLu === null || R.alcLu === undefined ? 0 : R.alcLu, po = R.po === null || R.po === undefined ? 0 : R.po;
    h += '<div class="ason-barre"><span>Niveau SatMe</span><b>' + Math.round(R.niveauDb) + ' dB</b></div>' +
      '<div class="ason-barre"><span>ALC</span><div class="hs-niv-g"><i style="width:' + Math.min(100, Math.round(alc * 100 / 120)) + '%;background:' + (alc >= 12 ? 'var(--ambre)' : 'var(--ok)') + '"></i></div><span class="petit">' + alc + '</span></div>' +
      '<div class="ason-barre"><span>Po</span><div class="hs-niv-g"><i style="width:' + Math.min(100, Math.round(po * 100 / 255)) + '%"></i></div><span class="petit">' + po + '</span></div>';
  }
  if (err) h += '<div class="ason-res ambre">⚠ ' + esc(err) + '</div>';
  else if (!actif && R.message) h += '<div class="ason-res ' + (R.ok === false ? 'ambre' : 'ok') + '">' + (R.ok === false ? '⚠ ' : '✓ ') + esc(R.message) + '</div>';
  if (R.actif) h += '<button class="ason-stop" onclick="f8txArret()" title="Couper tout de suite : PTT relâché, modes remis comme avant (Échap aussi)">■ STOP</button>';
  return '<div class="ason-suivi" role="status" aria-live="polite">' + h + '</div>';
}
/** Réglages › Poste › Son du poste: the button and the follow-up, in the place kept for them. */
function asonRegleBloc() {
  var b = g('sp-regle'); if (!b) return;
  var k = g('sp-carte'), X = ASON.am || F8TX || {}, R = X.reglageNiveau || {};
  if (!k || k.hidden || !asonIc9700() || !R.possible) { b.hidden = true; return; }
  g('sp-regle-b').disabled = !!(R.actif || R.remise);
  var h = asonSuivi(R, ASON.erreur);
  var z = g('sp-regle-suivi'); if (z.dataset.h !== h) { z.dataset.h = h; z.innerHTML = h; }
  b.hidden = false;
}
async function asonPoll(vie) {
  try { var r = await fetch('api/ft8/tx?' + (vie ? 'vie=1&' : '') + 'client=' + TX_CLIENT); var j = await r.json(); if (j && (j.menusPoste || j.reglageNiveau)) ASON.am = j; } catch (x) {}
  asonBloc(); if (g('ason-dlg').open) asonRend();
}
// While the setting runs (and just after the click): twice a second, with the « page is there » sign the server needs to go on.
setInterval(function () {
  var R = ASON.am && ASON.am.reglageNiveau, vif = !!(R && (R.actif || R.remise));
  if (!vif && !(ASON.suit && Date.now() < ASON.suit)) return;
  if (document.hidden) return;
  asonPoll(true);
}, 500);
setInterval(function () {
  var k = g('sp-carte'), vis = k && !k.hidden && k.offsetParent !== null;
  if (document.hidden || window.SATME_TELEPHONE || !(vis || g('ason-dlg').open)) return;
  asonPoll();
}, 3000);
// ---- the window
var ASON_TITRES = ['Le poste et sa carte', 'Écoute', 'Menus du poste', 'Émission', 'Résumé'];
function asonOuvre(n) {
  if (window.SATME_TELEPHONE) { vue('reglages'); montreReglages('materiel'); return; }
  hsFerme(); asonOffreCache();
  ASON.n = n || 0; ASON.ecoute = ''; ASON.passe = false;
  if (!g('ason-dlg').open) g('ason-dlg').showModal();
  asonPoll(); asonRend();
}
function asonFermee() {
  // The window closed while the setting it started runs: that is « page gone », the setting stops.
  var R = ASON.am && ASON.am.reglageNiveau; if (ASON.depuis && R && R.actif) f8txArret();
  if (ASON.eu && (ecArret || ecWs)) arreteEcoute(); ASON.eu = false; }
function asonFerme() { g('ason-dlg').close(); }
function asonVa(d) {
  if (ASON.n === 4 && d > 0) { asonLs('satme-son-fait', '1'); asonFerme(); return; }
  ASON.n = Math.max(0, Math.min(4, ASON.n + d)); asonRend();
}
function asonChoisit(nom) {
  if (nom && nom !== 'sdr' && spSortieVisible()) asonLs('spMeme', '1');
  spEntree(nom).then(function () { asonRend(); });
}
function asonRend() {
  var n = ASON.n, c = g('ason-corps'), poste = asonCartePoste(), ok = !!(S && S.present), X = ASON.am || F8TX || {}, R = X.reglageNiveau || {}, h = '';
  txt('ason-n', 'étape ' + (n + 1) + ' sur 5 · ' + ASON_TITRES[n]);
  [].forEach.call(g('ason-pas').children, function (li, i) { li.className = i < n ? 'fait' : i === n ? 'ici' : ''; });
  g('ason-prec').disabled = n === 0;
  g('ason-suiv').textContent = n === 4 ? 'Terminé' : n === 3 && !ASON.passe && !(R.message || R.actif) ? 'Plus tard' : 'Suivant';
  g('ason-fin').hidden = n === 4;
  if (n === 0) {
    var mod = PX && PX.ok && !PX.absent ? String(PX.modele || 'poste').replace(/^IC(\d)/, function (m, d) { return 'IC-' + d; }) : '', actuel = S && S.actif ? S.appareil || '' : '';
    h = '<h4>1. Le poste et sa carte son</h4>' +
      '<p>SatMe cherche seul la carte son que le poste présente à l’ordinateur (pour l’IC-9700 : « USB Audio CODEC »).</p>' +
      asonPoint({ nom: 'Poste', etat: mod ? 'ok' : 'inconnu', texte: mod ? mod + (PX.connecte === false ? ' (CAT pas connecté)' : '') : 'aucun poste relié en CAT à ce PC : le son d’entrée peut quand même se régler.' }) +
      (poste ? asonPoint({ nom: 'Carte trouvée', etat: 'ok', texte: spNomSource(poste.nom) + (actuel === poste.nom ? ' · en écoute' : '') })
             : asonPoint({ nom: 'Carte trouvée', etat: 'ambre', texte: 'la carte du poste n’est pas reconnue : choisis-la dans la liste.' }));
    if (ok) {
      var opts = S.cartes.map(function (x) { return '<option value="' + escA(x.nom) + '"' + (x.nom === (actuel || (poste && poste.nom) || '') ? ' selected' : '') + '>' + esc(spLibCarte(x.lib || x.nom, x.poste)) + '</option>'; }).join('');
      h += '<div class="ligne"><span class="petit">Entrée (et sortie)</span><select id="ason-carte" onchange="asonChoisit(this.value)" aria-label="Carte son du poste">' + (poste || actuel ? '' : '<option value="">— choisir —</option>') + opts + '</select></div>';
    }
  } else if (n === 1) {
    var act = !!(S && S.actif), ec = !!(ecArret || ecWs);
    h = '<h4>2. Écoute</h4><p>Le vumètre bouge quand le poste donne du son (bruit de fond, station). Écoute-le aussi dans ce navigateur.</p>' +
      '<div class="hs-niv" style="margin:6px 0"><div class="hs-niv-g"><i id="ason-vu" style="width:' + (act ? Math.round(Math.min(1, S.niveau) * 100) : 0) + '%;background:' + (S && S.niveau > 0.9 ? 'var(--danger)' : 'var(--ok)') + '"></i></div><span class="petit">' + esc(act ? spNomSource(S.appareil) + ' · ' + S.rate + ' Hz' : 'son arrêté') + '</span></div>' +
      (act ? '' : S && S.occupee ? asonPoint({ nom: 'Entrée', etat: 'ambre', texte: (S.erreur || 'carte « ' + S.occupee + ' » occupée par un autre logiciel') + ' : libère-la dans l’autre logiciel puis clique Écouter.' }) +
        '<div class="ligne"><button class="primaire" onclick="asonChoisit(\'' + escA(S.occupee).replace(/'/g, '') + '\')">Écouter</button></div>'
        : asonPoint({ nom: 'Entrée', etat: 'ambre', texte: 'le son n’est pas en marche : reviens à l’étape 1 et choisis la carte.' })) +
      '<div class="ligne"><button onclick="ASON.eu = !(ecArret || ecWs); hsEcoute(); setTimeout(asonRend, 500)"' + (act || (S && S.sdrActif) ? '' : ' disabled') + '>' + (ec ? '■ Arrêter l’écoute' : '🔈 Écouter') + '</button>' +
      '<b>Tu entends le poste ?</b><button class="' + (ASON.ecoute === 'oui' ? 'primaire' : '') + '" onclick="ASON.ecoute=\'oui\'; asonRend()">Oui</button><button class="' + (ASON.ecoute === 'non' ? 'primaire' : '') + '" onclick="ASON.ecoute=\'non\'; asonRend()">Non</button></div>' +
      (ASON.ecoute === 'non' ? '<p>Rien ? Vérifie le volume (AF) du poste et son squelch, le volume de la carte dans le système, ou une autre carte à l’étape 1. Un vumètre qui bouge sans son ici = le navigateur est muet.</p>' : '');
  } else if (n === 2) {
    h = '<h4>3. Menus du poste</h4>';
    if (asonIc9700()) h += '<p>Ce que SatMe lit dans le poste (lecture seule). SatMe ne change jamais ces menus : si une ligne est en ambre, fais le changement sur le poste.</p>' + asonMenus().map(asonPoint).join('');
    else h += '<p>Sur ce poste SatMe ne lit pas les menus. Vérifie sur le poste que l’entrée de modulation prend le son USB de la carte (« DATA MOD » ou équivalent), que son niveau de modulation USB n’est pas à 0, et que le volume Windows / système de la carte n’est pas coupé.</p>';
  } else if (n === 3) {
    h = '<h4>4. Émission</h4><p>Pour que le poste module sans surmoduler, SatMe règle son propre niveau audio. <b>Sur ton clic, il prend la main sur le poste</b> : il le passe en mode données (USB-D…) et attend qu’il le confirme, émet un son continu en lisant l’ALC et la puissance, monte jusqu’à ce que l’ALC bouge, recule un peu et garde cette valeur (8 s au plus), puis relâche l’émission et remet le poste comme avant. Il n’a besoin ni de l’écoute FT8 ni d’un message armé. Mêmes garde-fous que le bouton Tune (puissance maximale, minuterie, ■ STOP / Échap). <b>Rien ne part sans ton clic.</b> Charge ou antenne branchée avant.</p>' +
      (R.possible ? '<div class="ligne"><button id="ason-regle" onclick="f8sonOuvre()"' + (X.arme || X.emet || R.actif || R.remise ? ' disabled' : '') + '>🎚 Réglage du son d’émission…</button></div>'
        : '<p>Le réglage du niveau demande un IC-9700 relié en CAT : ici il n’est pas disponible. Tu pourras le faire plus tard, dans Émission FT8/FT4 › Réglages son.</p>') +
      asonSuivi(R, ASON.erreur);
  } else {
    var entree = S && S.actif && poste && S.appareil === poste.nom, mn = asonMenus(), pts = [];
    pts.push({ nom: 'Carte du poste', etat: poste ? 'ok' : 'ambre', texte: poste ? spNomSource(poste.nom) : 'non reconnue : à choisir (étape 1).' });
    pts.push({ nom: 'Entrée en marche', etat: entree ? 'ok' : 'ambre', texte: entree ? 'les décodeurs entendent le poste.' : S && S.actif ? 'les décodeurs écoutent ' + spNomSource(S.appareil) + ' et non la carte du poste.' : 'le son est arrêté.' });
    pts.push({ nom: 'Écoute', etat: ASON.ecoute === 'oui' ? 'ok' : ASON.ecoute === 'non' ? 'ambre' : 'inconnu', texte: ASON.ecoute === 'oui' ? 'tu entends le poste.' : ASON.ecoute === 'non' ? 'tu n’entends rien : voir l’étape 2.' : 'pas vérifiée.' });
    mn.forEach(function (p) { pts.push(p); });
    pts.push({ nom: 'Niveau d’émission', etat: R.message ? (R.ok === false ? 'ambre' : 'ok') : 'inconnu', texte: R.message || 'pas réglé (Émission FT8/FT4 › Réglages son › Régler le niveau).' });
    h = '<h4>5. Résumé</h4>' + pts.map(asonPoint).join('');
  }
  if (c.dataset.h !== h) { c.dataset.h = h; c.innerHTML = h; }
}
// ---- the first start: offered, never imposed; and the links from where sound goes wrong
function asonOffreCache() { g('ason-offre').hidden = true; }
function asonOffreOk() { asonLs('satme-son-offre', '1'); asonOuvre(0); }
function asonOffreTard() { asonLs('satme-son-offre', '1'); asonOffreCache(); }
function asonOffre() {
  if (window.SATME_TELEPHONE || asonLs('satme-son-fait') === '1' || asonLs('satme-son-offre') === '1') return;
  if (!g('ason-offre').hidden || document.querySelector('dialog[open]') || (typeof GD !== 'undefined' && GD.v)) return;
  if (!(S && S.present && S.cartes && PX)) return;
  // No output set: no card chosen for the rig's sound and none recognised.
  if (!spSortieVisible() || PX.carte || asonCartePoste()) return;
  g('ason-offre').hidden = false;
}
setInterval(asonOffre, 5000);
function asonLien(tx) { return '<a href="#" class="ason-lien" onclick="event.preventDefault(); asonOuvre(' + (tx || 0) + ')">Configurer le son…</a>'; }
"""
}

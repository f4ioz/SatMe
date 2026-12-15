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
 * Réglages › Poste et rotor: the station's diagram at the top of the page (PC, CAT link, rig, sound in and out, antenna, rotator,
 * polarisation), each node green / amber / grey / red, and the layout under it (rig and sound side by side, rotator and polarisation
 * below, the rest folded under « Autres appareils »).
 *
 * Nothing here acts on the hardware: the state is computed from what the page already reads (api/etat, the sound sources, the transmit
 * card, the rig's menus read-only, api/polar). [psEtats] is a pure function (tested under node with simulated states).
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object PageStationJs {

    const val CSS = """
  /* ---------------------------------------------------------------- Réglages › Poste et rotor : le schéma (PageStationJs) */
  .reg-cartes > .ps-pleine { grid-column:1 / -1; }
  .ps-schema { padding:10px 12px; border:1px solid var(--ligne-forte); border-radius:var(--r3); background:var(--s1); }
  .ps-tete { display:flex; align-items:center; gap:10px; flex-wrap:wrap; margin-bottom:8px; }
  .ps-tete b { font-size:var(--fs-l, 16px); }
  .ps-compteur { margin-left:auto; padding:2px 10px; border-radius:20px; font-weight:800; font-size:var(--fs-s); border:2px solid var(--c, var(--ligne-forte)); color:var(--c, var(--texte)); }
  .ps-chaine { display:flex; align-items:center; gap:0; }
  .ps-lien { flex:1 1 10px; min-width:8px; height:0; border-top:4px solid var(--c, var(--ligne-forte)); border-radius:2px; position:relative; }
  .ps-lien.ps-gris { border-top-style:dashed; }
  .ps-n { --c:var(--texte-2); position:relative; flex:0 0 auto; width:104px; box-sizing:border-box; display:flex; flex-direction:column; align-items:center; gap:3px; padding:8px 4px 6px;
    border:2px solid var(--c); border-radius:var(--r3); background:color-mix(in srgb, var(--c) 9%, var(--s2)); color:var(--texte); cursor:pointer; font:inherit; text-align:center; }
  .ps-n:hover, .ps-n:focus-visible { background:color-mix(in srgb, var(--c) 18%, var(--s2)); outline:none; box-shadow:0 0 0 2px color-mix(in srgb, var(--c) 40%, transparent); }
  .ps-ok { --c:var(--ok); } .ps-ambre { --c:var(--warn); } .ps-gris { --c:var(--texte-2); } .ps-rouge { --c:var(--danger); }
  .ps-n.ps-gris { border-style:dashed; }
  .ps-i { display:block; width:38px; height:38px; color:var(--c); }
  .ps-i svg, .ps-pic svg { width:100%; height:100%; fill:none; stroke:currentColor; stroke-width:1.8; stroke-linecap:round; stroke-linejoin:round; }
  .ps-l { font-size:var(--fs-s); font-weight:700; line-height:1.15; }
  .ps-s { font-size:var(--fs-xs); color:var(--texte-2); line-height:1.1; min-height:1.1em; }
  .ps-fl { width:16px; height:8px; vertical-align:middle; fill:none; stroke:currentColor; stroke-width:1.5; stroke-linecap:round; stroke-linejoin:round; }
  .ps-m { position:absolute; top:-9px; right:-7px; width:20px; height:20px; border-radius:50%; display:grid; place-items:center; font-size:12px; font-weight:900; line-height:1;
    background:var(--c); color:var(--s0); border:2px solid var(--s1); }
  .ps-suite { margin-top:10px; padding:7px 10px; border-radius:var(--r2); background:var(--s2); border-left:4px solid var(--c, var(--ligne-forte)); font-size:var(--fs-m); font-weight:600; }
  .ps-info { margin-top:4px; min-height:1.3em; color:var(--texte-2); }
  .ps-pic { display:inline-block; width:26px; height:26px; vertical-align:-6px; margin-right:6px; color:var(--rx); }
  .ps-pas { --c:var(--texte-2); display:inline-block; padding:1px 9px; border-radius:20px; font-size:var(--fs-s); font-weight:700; border:2px solid var(--c); color:var(--c); background:color-mix(in srgb, var(--c) 10%, transparent); white-space:nowrap; }
  .ps-pas.ps-gris { border-style:dashed; }
  .ps-pas.ps-ok { --c:var(--ok); } .ps-pas.ps-ambre { --c:var(--warn); } .ps-pas.ps-rouge { --c:var(--danger); }
  .ps-aide { margin:2px 0 8px; font-size:var(--fs-s); color:var(--texte-2); }
  .ps-rang { display:grid; grid-template-columns:repeat(2, minmax(0, 1fr)); gap:10px; align-items:stretch; }
  .ps-rang > .carte { margin:0; height:auto; box-sizing:border-box; min-width:0; }
  .ps-rang > .carte[hidden] { display:none; }
  .ps-rang:has(> .carte[hidden]) { grid-template-columns:minmax(0, 1fr); }
  .ps-bloc { display:flex; flex-direction:column; gap:10px; min-width:0; }
  .ps-bloc > .carte { margin:0; }
  .ps-av { margin-top:8px; }
  .ps-av > summary, .ps-autres > summary { cursor:pointer; font-size:var(--fs-s); font-weight:700; color:var(--texte-2); }
  .ps-autres { border:1px dashed var(--ligne-forte); border-radius:var(--r3); padding:8px 12px; }
  .ps-autres[open] > summary { margin-bottom:10px; }
  .ps-autres > .reg-cartes { display:grid; grid-template-columns:repeat(auto-fit, minmax(420px, 1fr)); gap:10px; align-items:start; }
  .carte.ps-eclair { animation:ps-eclair 2.4s ease-out 1; }
  @keyframes ps-eclair { 0%, 40% { box-shadow:0 0 0 3px var(--rx); } 100% { box-shadow:0 0 0 0 transparent; } }
  @media (max-width:900px) {
    .ps-rang { grid-template-columns:minmax(0, 1fr); }
    .ps-chaine { display:grid; grid-template-columns:repeat(4, minmax(0, 1fr)); gap:10px 8px; }
    .ps-lien { display:none; }
    .ps-n { width:auto; min-width:0; padding:8px 2px 6px; }
    .ps-i { width:34px; height:34px; }
    .ps-autres > .reg-cartes { grid-template-columns:minmax(0, 1fr); }
  }
"""

    const val CODE = """
// ------------------------------------------------------------------ Réglages › Poste et rotor : schéma de la station (lecture seule)
var PS_ICO = {
  pc: '<rect x="3" y="4" width="18" height="12" rx="2"/><path d="M8 20h8M12 16v4"/>',
  cat: '<circle cx="5.5" cy="12" r="2"/><circle cx="18.5" cy="6.5" r="2"/><rect x="16.5" y="15" width="4" height="4"/><path d="M7.5 12h6l3-5.5M13.5 12l3 4"/>',
  poste: '<rect x="3" y="9" width="18" height="11" rx="2"/><path d="M7 9l10-5"/><circle cx="16.5" cy="14.5" r="2.7"/><path d="M6 13h5M6 16h5"/>',
  sonin: '<path d="M4 15v-3a8 8 0 0116 0v3"/><rect x="3" y="14" width="4" height="6" rx="1.2"/><rect x="17" y="14" width="4" height="6" rx="1.2"/>',
  sonout: '<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0014 0M12 18v3M9 21h6"/>',
  antenne: '<path d="M12 12v9M8 21h8"/><circle cx="12" cy="10" r="1.8"/><path d="M7.7 6a6 6 0 000 8M16.3 6a6 6 0 010 8M4.7 3.8a10 10 0 000 12.4M19.3 3.8a10 10 0 010 12.4"/>',
  rotor: '<path d="M20 12a8 8 0 11-2.6-5.9"/><path d="M20.5 3.5v4.5H16"/><circle cx="12" cy="12" r="2"/>',
  pol: '<path d="M3 5v14M3 12h6M9 5v14"/><path d="M13.5 5l3.5 14 3.5-14"/>',
  choix: '<rect x="3" y="4" width="8" height="7" rx="1.5"/><rect x="13" y="4" width="8" height="7" rx="1.5"/><rect x="3" y="13" width="8" height="7" rx="1.5"/><path d="M14.5 17l2 2 4-4.5"/>'
};
var PS_FL = '<svg class="ps-fl" viewBox="0 0 16 8" aria-label="vers"><path d="M0.5 4h14M11 1l3.5 3-3.5 3"/></svg>';
function psSvg(n) { return '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false">' + (PS_ICO[n] || '') + '</svg>'; }
var PS_RANG = { ok: 0, ambre: 1, gris: 2, rouge: 3 };
var PS_MARQUE = { ok: '✓', ambre: '!', gris: '–', rouge: '✕' };
var PS_MOT = { ok: 'prêt', ambre: 'à vérifier', gris: 'à faire', rouge: 'erreur' };
/** The weakest state of a list (red, then grey, then amber, then green); the optional nodes left grey do not count. */
function psPire(l) {
  var p = 'ok';
  l.forEach(function (n) { if (!n || (n.fac && n.etat === 'gris')) return; if (PS_RANG[n.etat] > PS_RANG[p]) p = n.etat; });
  return p;
}
/**
 * The state of every node from what the page already reads. m: { cat, rotor, son: { present, actif, erreur, cartes, appareil, sonRecent }, px, menus, pol,
 * ic9700, tel }. Never touches the hardware. Returns { noeuds: [ { id, etat, texte, suivant, fac } ], pret, total, suivant }.
 */
function psEtats(m) {
  var c = m.cat || {}, r = m.rotor || {}, s = m.son || {}, px = m.px || null, pol = m.pol || null, men = m.menus || [], N = [];
  var erreurRe = /erreur|échec|impossible|introuvable|refus|ne répond pas|timeout/i;
  function nv(id, etat, texte, suivant, fac) { var o = { id: id, etat: etat, texte: texte, suivant: suivant || '', fac: !!fac }; N.push(o); return o; }
  // The PC itself
  nv('pc', 'ok', 'SatMe-PC tourne : c’est le point de départ.', '');
  // The CAT link and the rig
  var liaison = c.liaison ? ' (' + c.liaison + ')' : '', modele = c.modele || 'le poste';
  if (c.connecte) {
    nv('cat', c.muet ? 'ambre' : 'ok', c.muet ? 'Liaison CAT ouverte' + liaison + ' mais le poste ne répond pas : à vérifier.' : 'Liaison CAT ouverte' + liaison + ', le poste répond.',
      'vérifier que le poste répond (câble, vitesse, adresse CI-V)');
    if (c.simule) nv('poste', 'ok', modele + ' simulé : rien n’est ouvert, pratique pour essayer.', '');
    else if (c.lectureIncertaine || c.modeIncertain) nv('poste', 'ambre', modele + ' connecté, mais sa lecture est incertaine : à vérifier.', 'vérifier la lecture du poste (fréquence et mode)');
    else if (c.dl === null || c.dl === undefined) nv('poste', 'ambre', modele + ' connecté, fréquence pas encore lue.', 'attendre la première lecture du poste');
    else nv('poste', 'ok', modele + ' connecté et lu : le poste suit le satellite.', '');
  } else {
    var ko = erreurRe.test(String(c.statut || ''));
    nv('cat', ko ? 'rouge' : 'gris', ko ? 'Liaison CAT en erreur : ' + c.statut : 'Pas de liaison CAT : choisis ton poste puis Connecter.',
      ko ? 'corriger la liaison CAT (' + c.statut + ')' : 'connecter le poste : choisis-le, puis son port, puis Connecter');
    nv('poste', 'gris', 'Poste pas connecté.', 'connecter le poste');
  }
  // The sound in
  var cartes = s.cartes || [], poste = null; cartes.forEach(function (k) { if (k.poste) poste = k; });
  if (!s.present || !cartes.length) nv('sonin', 'gris', 'Aucune carte son détectée : branche le câble USB du poste.', 'brancher la carte son du poste (câble USB), puis « Rechercher à nouveau »');
  else if (s.occupee) nv('sonin', 'ambre', s.erreur || ('Carte « ' + s.occupee + ' » occupée par un autre logiciel.'), 'libère-la dans l’autre logiciel puis clique Écouter ; SatMe-PC la reprend aussi seul');
  else if (s.erreur) nv('sonin', 'rouge', 'Le son d’entrée est en erreur : ' + s.erreur, 'corriger l’entrée du son : ' + s.erreur);
  else if (!s.actif) nv('sonin', 'gris', 'Le son est arrêté : choisis la carte du poste dans Entrée.', 'choisir la carte son du poste (Son du poste › Entrée)');
  else if (/^Clé SDR|^sdr$/.test(String(s.appareil || '')) && m.ic9700) nv('sonin', 'ambre', 'L’entrée est la clé SDR, pas la carte du poste.', 'choisir la carte son du poste (Son du poste › Entrée)');
  else if (poste && m.ic9700 && s.appareil && s.appareil !== poste.nom && !/^Clé SDR|^sdr$/.test(String(s.appareil))) nv('sonin', 'ambre', 'L’entrée n’est pas la carte du poste (' + poste.nom + ') : à vérifier.', 'choisir la carte du poste dans Entrée, ou garder celle-ci si c’est voulu');
  else if (!s.sonRecent) nv('sonin', 'ambre', 'Carte ouverte, mais aucun son pour l’instant : poste éteint, volume à zéro ou mauvaise carte.', 'vérifier que le poste est allumé et que son volume n’est pas à zéro');
  else {
    var os = null; men.forEach(function (p) { if (/Output Select/.test(p.nom) && p.etat === 'ambre') os = p; });
    if (os) nv('sonin', 'ambre', 'Son présent, mais ' + os.texte, os.texte);
    else nv('sonin', 'ok', 'Carte son reconnue et du son présent' + (s.associee ? ' ; carte associée à ce poste ✓.' : '.'), '');
  }
  // The sound out
  var sv = !!(px && px.ok && !px.absent) && !m.tel;
  if (!sv) nv('sonout', 'gris', 'Pas de poste d’émission relié à ce PC : la sortie son est facultative (réception seule).', '', true);
  else {
    var cn = px.carte || '', trouvee = cn ? cartes.some(function (k) { return k.nom === cn; }) : !!poste;
    if (cn && !trouvee && s.present) nv('sonout', 'rouge', 'La carte de sortie « ' + cn + ' » est introuvable.', 'choisir la carte de sortie du poste (Son du poste › Sortie)');
    else if (!cn && !poste) nv('sonout', 'gris', 'La carte du poste n’est pas reconnue : choisis la sortie.', 'choisir la carte de sortie du poste (Son du poste › Sortie)');
    else if (!m.ic9700) nv('sonout', 'ok', 'Sortie son vers le poste choisie.', '');
    else {
      var pb = null, lus = false; men.forEach(function (p) { if (/Output Select/.test(p.nom)) return; if (p.etat === 'ambre' && !pb) pb = p; if (p.etat === 'ok') lus = true; });
      if (pb) nv('sonout', 'ambre', 'Sortie choisie, mais ' + pb.texte, pb.texte);
      else if (!lus) nv('sonout', 'ambre', 'Sortie choisie ; menus du poste pas encore lus (le poste doit être connecté en CAT).', 'connecter le poste pour vérifier ses menus (DATA MOD, USB MOD Level)');
      else nv('sonout', 'ok', 'Sortie son vers le poste choisie, menus du poste conformes.', '');
    }
  }
  // The antenna (follows the mast or the polarisation box), the rotator, the polarisation
  var rko = !r.connecte && erreurRe.test(String(r.statut || ''));
  var rot;
  if (r.connecte) {
    if (r.simule) rot = nv('rotor', 'ok', 'Rotor simulé : rien ne bouge, pratique pour essayer.', '');
    // The diag list is the connection trace (port tried, « le contrôleur répond… »), not a fault: only its last line helps when no position came.
    else if (r.az === null || r.az === undefined) { var dz = (r.diag && r.diag.length) ? String(r.diag[r.diag.length - 1] || '').trim() : '';
      rot = nv('rotor', 'ambre', 'Rotor connecté, position pas encore lue' + (dz ? ' (' + dz + ')' : '') + '.', 'attendre la première position du rotor'); }
    else rot = nv('rotor', 'ok', 'Rotor connecté, position lue.', '');
  } else rot = nv('rotor', rko ? 'rouge' : 'gris', rko ? 'Rotor en erreur : ' + r.statut : 'Rotor pas connecté.', rko ? 'corriger le rotor (' + r.statut + ')' : 'connecter le rotor (ou « Rotor simulé » pour essayer)');
  var pl;
  if (!pol || pol.connexion === undefined || pol.connexion === 'coupe') pl = nv('pol', 'gris', 'Polarisation : aucun boîtier, facultatif.', '', true);
  else if (pol.connexion === 'connecte') pl = nv('pol', 'ok', 'Boîtier de polarisation connecté' + (pol.virtuel ? ' (virtuel)' : '') + '.', '', true);
  else if (pol.connexion === 'erreur') pl = nv('pol', 'rouge', 'Boîtier de polarisation en erreur.', 'corriger le boîtier de polarisation', true);
  else pl = nv('pol', 'ambre', 'Boîtier de polarisation : en attente.', 'attendre le boîtier de polarisation', true);
  var an = (rot.etat === 'ok' || pl.etat === 'ok') ? nv('antenne', 'ok', 'Antenne pilotée (rotor ou polarisation en service).', '', true) : nv('antenne', 'gris', 'Antenne : rien à régler dans SatMe, facultatif.', '', true);
  // Chain order: PC, CAT, rig, sound in, sound out, antenna, rotator, polarisation
  var ordre = ['pc', 'cat', 'poste', 'sonin', 'sonout', 'antenne', 'rotor', 'pol'], par = {};
  N.forEach(function (n) { par[n.id] = n; });
  var L = ordre.map(function (i) { return par[i]; }), req = L.filter(function (n) { return !n.fac; }), pret = req.filter(function (n) { return n.etat === 'ok'; }).length;
  var sui = '';
  for (var i = 0; i < req.length; i++) if (req[i].etat !== 'ok') { sui = req[i].suivant || req[i].texte; break; }
  if (!sui) L.forEach(function (n) { if (!sui && n.fac && (n.etat === 'ambre' || n.etat === 'rouge')) sui = n.suivant || n.texte; });
  return { noeuds: L, pret: pret, total: req.length, suivant: sui };
}
/** The input now open is the card associated to the rig in use (Réglages › Poste › Son du poste). */
function psAssociee(s) {
  try {
    var so = (typeof CAT_SON !== 'undefined' && typeof g === 'function' && g('cat-modele')) ? CAT_SON[g('cat-modele').value] : null;
    return !!(so && so.entree && s.appareil && so.entree.replace(/\s*\[[^\]]*\]\s*$/, '') === String(s.appareil).replace(/\s*\[[^\]]*\]\s*$/, ''));
  } catch (x) { return false; }
}
var PS_NOM = { pc: ['SatMe-PC', 'ce PC'], cat: ['Liaison CAT', 'USB ou réseau'], poste: ['Poste', 'radio'], sonin: ['Son entrée', 'poste → PC'], sonout: ['Son sortie', 'PC → poste'],
  antenne: ['Antenne', 'facultatif'], rotor: ['Rotor', 'azimut / élévation'], pol: ['Polarisation', 'H / V, facultatif'] };
var PS_CIBLE = { cat: 'ps-poste', poste: 'ps-poste', sonin: 'sp-carte', sonout: 'sp-carte', rotor: 'ps-rotor', pol: 'polr-carte', antenne: 'ps-rotor' };
var PS_VU = { t: 0, d: 0 }, PS_R = null, PS_ID = '';
/** The page's own readings, gathered for psEtats (reads only). */
function psCollecte() {
  var tel = !!window.SATME_TELEPHONE, s = typeof S !== 'undefined' ? S : null, now = Date.now();
  if (s && s.actif && s.niveau > 0.003) PS_VU.t = now;
  var menus = []; try { if (typeof asonIc9700 === 'function' && asonIc9700() && typeof asonMenus === 'function') menus = asonMenus(); } catch (x) {}
  var ic = false; try { ic = typeof asonIc9700 === 'function' && asonIc9700(); } catch (x) {}
  var e = typeof E !== 'undefined' ? E : null;
  return { cat: e ? e.cat : null, rotor: e ? e.rotor : null, tel: tel,
    son: s ? { present: !!(s.present && s.cartes), actif: !!s.actif, erreur: s.erreur || '', occupee: s.occupee || '', cartes: s.cartes || [], appareil: s.appareil || '', sonRecent: now - PS_VU.t < 120000, associee: psAssociee(s) } : { present: false },
    px: typeof PX !== 'undefined' ? PX : null, menus: menus, pol: typeof POL !== 'undefined' ? POL : null, ic9700: ic };
}
function psNoeudHtml(n) {
  var nom = PS_NOM[n.id], tip = nom[0] + ' : ' + n.texte + ' (' + PS_MOT[n.etat] + ')';
  return '<button type="button" class="ps-n ps-' + n.etat + '" data-n="' + n.id + '" role="listitem" title="' + escA(tip) + '" aria-label="' + escA(tip) + '" onclick="psVa(\'' + n.id + '\')" onmouseenter="psInfo(\'' + n.id + '\')" onfocus="psInfo(\'' + n.id + '\')">' +
    '<span class="ps-i">' + psSvg(n.id) + '</span><span class="ps-l">' + nom[0] + '</span><span class="ps-s">' + nom[1].replace(/→/g, PS_FL) + '</span><span class="ps-m" aria-hidden="true">' + PS_MARQUE[n.etat] + '</span></button>';
}
function psInfo(id) {
  var n = PS_R && PS_R.noeuds.filter(function (x) { return x.id === id; })[0], z = g('ps-info'); if (!n || !z) return;
  PS_ID = id; z.textContent = PS_NOM[id][0] + ' — ' + PS_MARQUE[n.etat] + ' ' + n.texte;
}
/** A click on a node: the matching block scrolls into view (in its own column) and lights up. */
function psVa(id) {
  psInfo(id);
  var cible = PS_CIBLE[id]; if (!cible) { var c0 = g('reg-corps'); if (c0) c0.scrollTop = 0; return; }
  var k = g(cible); if (!k) return;
  var d = k.closest('details'); if (d) d.open = true;
  if (k.hidden) return;
  k.scrollIntoView({ block: 'nearest', behavior: 'smooth' });
  k.classList.remove('ps-eclair'); void k.offsetWidth; k.classList.add('ps-eclair');
  setTimeout(function () { k.classList.remove('ps-eclair'); }, 2600);
}
function psRend() {
  var z = g('ps-chaine'); if (!z) return;
  var sec = z.closest('.reg-sec'); if (sec && sec.hidden) return;
  var R = psEtats(psCollecte()); PS_R = R;
  var h = '';
  R.noeuds.forEach(function (n, i) {
    if (i) h += '<span class="ps-lien ps-' + psPire([R.noeuds[i - 1].fac && R.noeuds[i - 1].etat === 'gris' ? { etat: 'gris' } : R.noeuds[i - 1], n.fac && n.etat === 'gris' ? { etat: 'gris' } : n]) + '" aria-hidden="true"></span>';
    h += psNoeudHtml(n);
  });
  if (z.dataset.h !== h) { z.dataset.h = h; z.innerHTML = h; }
  var tout = R.pret === R.total, c = g('ps-compteur'); R.suivant = String(R.suivant || '').replace(/[.\s]+$/, '');
  c.textContent = R.pret + '/' + R.total + ' prêts'; c.className = 'ps-compteur ps-' + (tout ? 'ok' : R.pret ? 'ambre' : 'gris');
  var su = g('ps-suite'); su.className = 'ps-suite ps-' + (tout ? 'ok' : 'ambre');
  su.textContent = tout ? '✓ Tout est prêt. Tu peux suivre un satellite.' + (R.suivant ? ' À regarder : ' + R.suivant + '.' : '') : 'Étape suivante : ' + R.suivant + '.';
  // The blocks' state, same code as the diagram
  var par = {}; R.noeuds.forEach(function (n) { par[n.id] = n; });
  var blocs = { poste: [par.cat, par.poste], son: [par.sonin, par.sonout], rotor: [par.rotor], polar: [par.pol] };
  Object.keys(blocs).forEach(function (b) {
    var p = psPire(blocs[b]), e = document.querySelector('.ps-pas[data-b="' + b + '"]'); if (!e) return;
    var t = PS_MARQUE[p] + ' ' + PS_MOT[p]; if (e.textContent !== t) e.textContent = t; e.className = 'ps-pas ps-' + p;
  });
  if (PS_ID && !g('ps-info').textContent) psInfo(PS_ID);
}
/** Lays the page out: the diagram on top, then one block: the rig chosen, its CAT and its sound side by side (all under the rig's name), the rotator and polarisation under, the rest folded. */
function psMonte(sec) {
  var zone = sec.querySelector('.reg-cartes'); if (!zone || g('ps-schema')) return;
  var choix = g('ps-choix'), poste = g('ps-poste'), son = g('sp-carte'), rotor = g('ps-rotor'), polar = g('polr-carte');
  if (!poste || !son || !rotor || !polar || !choix) return;
  choix.classList.add('ps-pleine');
  var s = document.createElement('section'); s.className = 'ps-schema ps-pleine'; s.id = 'ps-schema'; s.setAttribute('aria-label', 'Schéma de la station');
  s.innerHTML = '<div class="ps-tete"><b>Ta station en un coup d’œil</b><span class="petit">clique sur un élément pour aller à son réglage</span><span class="ps-compteur" id="ps-compteur" role="status"></span></div>' +
    '<div class="ps-chaine" id="ps-chaine" role="list"></div><div class="ps-suite" id="ps-suite" role="status"></div><div class="ps-info petit" id="ps-info" aria-live="polite"></div>';
  var r1 = document.createElement('div'); r1.className = 'ps-rang ps-pleine'; r1.id = 'ps-rang1'; r1.appendChild(poste); r1.appendChild(son);
  var r2 = document.createElement('div'); r2.className = 'ps-rang ps-pleine'; r2.id = 'ps-rang2'; r2.appendChild(rotor); r2.appendChild(polar);
  var autres = [].slice.call(zone.children).filter(function (k) { return k.classList.contains('carte') && k !== choix; });
  var d = document.createElement('details'); d.className = 'ps-autres ps-pleine'; d.id = 'ps-autres';
  d.innerHTML = '<summary>Autres appareils : TH-D72, convertisseurs, journal Doppler, ADALM-PLUTO</summary><div class="reg-cartes"></div>';
  autres.forEach(function (k) { d.querySelector('.reg-cartes').appendChild(k); });
  zone.insertBefore(s, zone.firstChild); var bloc = document.createElement('div'); bloc.className = 'ps-bloc ps-pleine'; bloc.id = 'ps-bloc-poste'; bloc.appendChild(choix); bloc.appendChild(r1);
  zone.appendChild(bloc); zone.appendChild(r2); zone.appendChild(d);
  [].forEach.call(document.querySelectorAll('.ps-pic[data-ico]'), function (e) { e.innerHTML = psSvg(e.dataset.ico); });
  psRend();
}
setInterval(function () { if (!document.hidden) psRend(); }, 1000);
"""
}

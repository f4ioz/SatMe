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
 * The « Poste » tab (Station): **the rig's functions**, generated from the rig's table
 * ([fr.f4ioz.satcombo.cat.fonctions.CapacitesPoste]) — one tab per group (receiver, filters, signal processing, CW, voice, memories, antenna,
 * meters, transmit), one tile per function (a switch, a slider, a choice, an action, or a meter), the state of each (read, mute, refused, written
 * with no read-back). Reading is economical (the server reads a group when it is asked and the reading is old; ten pages share one cache), a
 * writing is read back and a refusal is said, never forced.
 *
 * Works the same from another device: the routes are the page's own (`api/poste/fonctions`, `api/poste/fonction`, `api/poste/fonction/emission`)
 * and answer to the rights SatMe-PC already has (this PC, or a session). The transmit-side functions are marked and take their own route; nothing
 * here keys the transmitter.
 *
 * Plain constants: no Kotlin template in here (no dollar sign), and the JS uses no template literals.
 */
object FonctionsPosteJs {

    const val CSS = """
  /* ---------------------------------------------------------------- the rig's functions (FonctionsPosteJs) */
  #v-poste .fp { display:flex; flex-direction:column; gap:var(--sp3); padding:var(--sp3) var(--sp4); height:calc(100vh - 118px); min-height:360px; box-sizing:border-box; }
  .fp-tete { display:flex; align-items:center; gap:var(--sp3); flex-wrap:wrap; margin:0 !important; padding:10px 14px; border-left:4px solid var(--rx); }
  .fp-tete svg { width:30px; height:30px; fill:var(--rx); flex:none; }
  .fp-nom { font-size:var(--fs-xl); font-weight:800; }
  .fp-etat { font-size:var(--fs-s); }
  .fp-etat.ok { color:var(--ok); } .fp-etat.warn { color:var(--warn); }
  .fp-tete .fp-aide-b { margin-left:auto; min-height:32px; }
  .fp-aide { margin:0 !important; font-size:var(--fs-m); line-height:1.5; }
  .fp-groupes { display:flex; gap:6px; flex-wrap:wrap; }
  .fp-groupes button { display:flex; gap:7px; align-items:center; min-height:34px; padding:4px 12px; border-radius:var(--r4); background:var(--s2); border:1px solid var(--ligne); --c:var(--rx); }
  .fp-groupes button svg { width:18px; height:18px; fill:var(--c); }
  .fp-groupes button[aria-selected=true] { border-color:var(--c); background:color-mix(in srgb, var(--c) 14%, transparent); box-shadow:inset 0 -3px 0 var(--c); }
  .fp-corps { flex:1; min-height:0; display:flex; flex-direction:column; gap:var(--sp3); }
  .fp-grille { flex:1; min-height:0; overflow:auto; display:grid; grid-template-columns:repeat(auto-fill, minmax(270px, 1fr)); gap:var(--sp3); align-content:start; padding:2px 4px 8px 0; }
  .fp-f { background:var(--s2); border:1px solid var(--ligne); border-top:3px solid var(--c, var(--rx)); border-radius:var(--r3); padding:10px 12px; display:flex; flex-direction:column; gap:8px; min-height:84px; box-sizing:border-box; }
  .fp-f[data-etat=muet], .fp-f[data-etat=refuse] { border-color:var(--warn); }
  .fp-fh { display:flex; align-items:center; gap:8px; }
  .fp-n { font-size:var(--fs-l); font-weight:700; flex:1; min-width:0; }
  .fp-v { font-family:var(--mono); font-size:var(--fs-xl); font-weight:700; font-variant-numeric:tabular-nums; }
  .fp-em, .fp-sp { font-style:normal; font-size:var(--fs-xs); font-weight:700; letter-spacing:.6px; text-transform:uppercase; padding:1px 7px; border-radius:20px; white-space:nowrap; }
  .fp-em { color:var(--tx); background:color-mix(in srgb, var(--tx) 16%, transparent); }
  .fp-sp { color:var(--warn); background:color-mix(in srgb, var(--warn) 16%, transparent); }
  .fp-pt { width:9px; height:9px; border-radius:50%; background:var(--texte-3); flex:none; }
  .fp-f[data-etat=ok] .fp-pt { background:var(--ok); } .fp-f[data-etat=attente] .fp-pt { background:var(--info); }
  .fp-f[data-etat=muet] .fp-pt, .fp-f[data-etat=refuse] .fp-pt { background:var(--warn); }
  .fp-f input[type=range] { width:100%; min-height:28px; margin:0; }
  .fp-inter { display:flex; align-items:center; gap:8px; min-height:34px; min-width:96px; padding:3px 10px 3px 4px; border-radius:20px; background:var(--s3); }
  .fp-inter i { width:34px; height:20px; border-radius:20px; background:var(--ligne-forte); position:relative; flex:none; transition:background var(--anim); }
  .fp-inter i::after { content:''; position:absolute; left:2px; top:2px; width:16px; height:16px; border-radius:50%; background:var(--texte); transition:left var(--anim); }
  .fp-inter[aria-checked=true] i { background:var(--c, var(--rx)); } .fp-inter[aria-checked=true] i::after { left:16px; background:var(--sur-vif); }
  .fp-seg { display:flex; flex-wrap:wrap; gap:4px; }
  .fp-seg button { min-height:32px; padding:3px 11px; border-radius:var(--r2); }
  .fp-seg button[aria-pressed=true] { background:color-mix(in srgb, var(--c, var(--rx)) 22%, transparent); border-color:var(--c, var(--rx)); }
  .fp-num { display:flex; gap:6px; } .fp-num input { width:90px; min-height:32px; }
  .fp-act { min-height:34px; }
  .fp-barre { height:8px; border-radius:6px; background:var(--s3); overflow:hidden; } .fp-barre b { display:block; height:100%; width:var(--n, 0%); background:var(--c, var(--rx)); transition:width var(--anim); }
  .fp-fe { font-size:var(--fs-s); color:var(--texte-2); min-height:15px; } .fp-f[data-etat=muet] .fp-fe, .fp-f[data-etat=refuse] .fp-fe { color:var(--warn); }
  .fp-mes { display:flex; flex-wrap:wrap; gap:6px 22px; align-items:center; margin:0 !important; padding:8px 14px; }
  .fp-mes[hidden] { display:none; }
  .fp-mes > .fp-mes-t { font-size:var(--fs-xs); font-weight:700; letter-spacing:.6px; text-transform:uppercase; color:var(--texte-2); }
  .fp-m { display:flex; align-items:center; gap:8px; flex:1 1 190px; min-width:0; --c:var(--texte-2); }
  .fp-m > span { font-size:var(--fs-s); color:var(--texte-2); white-space:nowrap; }
  .fp-m .fp-barre { flex:1; min-width:50px; }
  .fp-m .fp-v { font-size:var(--fs-m); min-width:48px; text-align:right; }
  .fp-m[data-etat=ok] { --c:var(--rx); }
  .fp-vide button { margin-top:10px; }
  .fp-vide { grid-column:1 / -1; padding:24px; text-align:center; color:var(--texte-2); border:1px dashed var(--ligne-forte); border-radius:var(--r3); }
  .fp-non { margin:0 !important; } .fp-non summary { cursor:pointer; font-weight:600; } .fp-non ul { margin:6px 0 0; padding-left:18px; max-height:140px; overflow:auto; font-size:var(--fs-s); }
  .fp-non li span { color:var(--texte-2); }
  @media (max-width:760px) { #v-poste .fp { height:auto; } .fp-grille { overflow:visible; } }
"""

    private const val HTML_BRUT = """
<div class="vue" id="v-poste" hidden>
  <div class="fp">
    <div class="carte fp-tete">
      @@ICONE@@
      <div><div class="fp-nom" id="fp-nom">Poste</div><div class="fp-etat" id="fp-etat" role="status"></div></div>
      <button type="button" class="fp-aide-b" id="fp-aide-b" onclick="fpAide()" aria-expanded="false" title="Comment ça marche">Comment ça marche ?</button>
    </div>
    <div class="carte fp-aide petit" id="fp-aide" hidden>
      Chaque tuile est un réglage de ton poste, lu et écrit par la liaison CAT que SatMe-PC tient déjà (un seul propriétaire du port : rien n'est ouvert ici).
      Une valeur est lue quand tu ouvres le groupe, puis de temps en temps : le poste n'est pas interrogé en boucle, et plusieurs écrans partagent les mêmes lectures.
      Quand tu changes un réglage, SatMe-PC l'écrit, le relit, et te dit ce que le poste a gardé. Un réglage que le poste refuse ou ne confirme pas est marqué en orange : il n'est jamais forcé.
      Les tuiles marquées <b style="color:var(--tx)">ÉMISSION</b> (puissance, micro, compresseur, VOX…) agissent sur l'émission du poste ; la puissance reste sous la limite de la bande, tout est inscrit au journal, et rien ici ne déclenche l'émission (ni PTT, ni accord de l'antenne).
      Sur « SUR PLACE », le réglage peut faire émettre le poste tout seul (VOX, break-in) : il n'est permis que depuis le PC de la station.
      Les mêmes tuiles marchent depuis un autre appareil, avec les droits que SatMe-PC lui donne.
    </div>
@@CADRAN@@
    <div class="fp-corps">
      <nav class="fp-groupes" id="fp-groupes" role="tablist" aria-label="Groupes de réglages du poste"></nav>
      <div class="carte fp-mes" id="fp-mes" hidden></div>
      <div class="fp-grille" id="fp-grille"></div>
      <details class="carte fp-non" id="fp-non" hidden><summary></summary><ul></ul></details>
    </div>
  </div>
</div>
"""

    private const val CODE_BRUT = """
// ---- FonctionsPosteJs.CODE ----
const FP = { T: null, actif: '', poste: '', vers: 0, edite: {}, minuteur: 0 };
const FP_ICO = { recepteur: 'radio', filtres: 'tune', dsp: 'graphic_eq', cw: 'cw', voix: 'mic', memoires: 'save', antenne: 'settings_input_antenna', mesures: 'straighten', emission: 'campaign' };
const FP_COUL = { recepteur: 'var(--rx)', filtres: 'var(--info)', dsp: 'var(--mark)', cw: 'var(--sat)', voix: 'var(--warn)', memoires: 'var(--ok)', antenne: 'var(--info)', mesures: 'var(--texte-2)', emission: 'var(--tx)' };
function fpEsc(t) { return String(t == null ? '' : t).replace(/[&<>"]/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]; }); }
/** The group shown, and the meters with it (one request; the server reads each function no more often than its own period). */
function fpAvecMesures() { return FP.actif !== 'mesures' && !!FP.T && (FP.T.groupes || []).some(function (x) { return x.id === 'mesures'; }); }
/** Under another group the meters are asked with one reading in two (every 5 s): the rig's line is left to the tracking. */
function fpUrl(complet) {
  const mes = fpAvecMesures() && (complet || (FP.tour = (FP.tour || 0) + 1) % 2 === 0);
  return 'api/poste/fonctions' + (FP.actif ? '?g=' + FP.actif + (mes ? ',mesures' : '') + (complet ? '' : '&compact=1') : '');
}
function fpMap() { const m = {}; ((FP.T && FP.T.fonctions) || []).forEach(function (f) { m[f.id] = f; }); return m; }
/** The value in its own unit (an Icom's levels 0-255 as a percentage, the CW pitch and speed in real units). */
function fpAffiche(f, v) {
  if (v == null) return '—';
  switch (f.unite) {
    case '/255': return Math.round(v * 100 / 255) + ' %';
    case 'cwhz': return Math.round(300 + v * 600 / 255) + ' Hz';
    case 'wpm648': return Math.round(6 + v * 42 / 255) + ' wpm';
    case 'pts': return v + ' / 30';
    case '': return String(v);
    default: return v + ' ' + f.unite;
  }
}
function fpOuvre() {
  fpCharge(true);
  if (!FP.minuteur) FP.minuteur = setInterval(function () { if (!document.hidden && !g('v-poste').hidden && FP.T) fpCharge(false); }, 2500);
}
function fpAide() { const a = g('fp-aide'); a.hidden = !a.hidden; g('fp-aide-b').setAttribute('aria-expanded', String(!a.hidden)); }
function fpOnglets() {
  const gs = (FP.T && FP.T.groupes) || [];
  g('fp-groupes').innerHTML = gs.map(function (x) {
    return '<button type="button" role="tab" data-fg="' + x.id + '" aria-selected="' + (x.id === FP.actif) + '" style="--c:' + (FP_COUL[x.id] || 'var(--rx)') + '">' + (FP_ICONES[x.id] || '') + '<span>' + fpEsc(x.fr) + '</span></button>';
  }).join('');
  g('fp-groupes').hidden = gs.length === 0;
}
/** The slider's top: the function's own, or the band's ceiling for the output power (the server refuses above it all the same). */
function fpMax(f) {
  const p = FP.T && FP.T.plafonds && FP.T.plafonds[f.id];
  return p != null ? Math.min(f.max, p) : f.max;
}
function fpCarte(f) {
  const c = FP_COUL[f.groupe] || 'var(--rx)';
  const marques = (f.emission ? '<em class="fp-em" title="Agit sur l’émission du poste : sous la limite de la bande, relue, inscrite au journal. Ne déclenche jamais l’émission.">émission</em>' : '') +
    (f.surPlace ? '<em class="fp-sp" title="Peut faire émettre le poste tout seul (son, manipulateur) : depuis le PC de la station seulement.">sur place</em>' : '');
  let tete = '', corps = '';
  if (!f.ecriture) { tete = '<b class="fp-v" data-val></b>'; corps = '<div class="fp-barre"><b data-barre></b></div>'; }
  else if (f.type === 'interrupteur') tete = '<button type="button" class="fp-inter" role="switch" data-sw aria-checked="false" aria-label="' + fpEsc(f.fr) + '"><i></i><span data-val></span></button>';
  else if (f.type === 'curseur') { tete = '<b class="fp-v" data-val></b>'; corps = '<input type="range" data-rg min="' + f.min + '" max="' + fpMax(f) + '" step="' + (f.pas || 1) + '" aria-label="' + fpEsc(f.fr) + '">'; }
  else if (f.type === 'choix') corps = '<div class="fp-seg" role="group" aria-label="' + fpEsc(f.fr) + '">' + f.choix.map(function (x) { return '<button type="button" data-ch="' + x.v + '" aria-pressed="false">' + fpEsc(x.fr) + '</button>'; }).join('') + '</div>';
  else if (f.min === f.max) tete = '<button type="button" class="fp-act" data-act="' + f.min + '">Faire</button>';
  else { tete = '<b class="fp-v" data-val></b>'; corps = '<div class="fp-num"><input type="number" data-num min="' + f.min + '" max="' + f.max + '" value="' + f.min + '" aria-label="' + fpEsc(f.fr) + '"><button type="button" class="fp-act" data-act="num">Faire</button></div>'; }
  return '<div class="fp-f" data-f="' + f.id + '" data-etat="" style="--c:' + c + '"><div class="fp-fh"><b class="fp-n">' + fpEsc(f.fr) + '</b>' + marques + tete + '<i class="fp-pt" data-pt aria-hidden="true"></i></div>' + corps + '<small class="fp-fe" data-fe></small></div>';
}
function fpGrille() {
  const fs = ((FP.T && FP.T.fonctions) || []).filter(function (f) { return f.groupe === FP.actif; });
  const gr = g('fp-grille');
  gr.innerHTML = fs.length ? fs.map(fpCarte).join('') : '<div class="fp-vide"><p>' + fpEsc((FP.T && FP.T.indisponible) || 'Aucune fonction pour ce poste.') + '</p>' +
    (FP.T && FP.T.indisponible ? '<button type="button" onclick="vue(\'reglages\'); montreReglages(\'materiel\')">Ouvrir Réglages › Poste et rotor</button>' : '') + '</div>';
  // The meters stay in sight under the groups while another group is set (the S-meter beside the RF gain, the preamp, the filters).
  const ms = fpAvecMesures() ? ((FP.T && FP.T.fonctions) || []).filter(function (f) { return f.groupe === 'mesures'; }) : [];
  const bm = g('fp-mes');
  bm.hidden = !ms.length;
  bm.innerHTML = ms.length ? '<span class="fp-mes-t">Mesures</span>' + ms.map(function (f) {
    return '<div class="fp-m" data-f="' + f.id + '" data-etat=""><span>' + fpEsc(f.fr) + '</span><div class="fp-barre"><b data-barre></b></div><b class="fp-v" data-val></b></div>';
  }).join('') : '';
  fs.concat(ms).forEach(function (f) { fpValeur(f, f.valeur, f.etat); });
  const n = (FP.T && FP.T.nonPilotes) || [], d = g('fp-non');
  d.hidden = !n.length;
  if (n.length) {
    d.querySelector('summary').textContent = 'Non piloté pour ce poste (' + n.length + ')';
    d.querySelector('ul').innerHTML = n.map(function (x) { return '<li><b>' + fpEsc(x.fr) + '</b> <span>' + fpEsc(x.raison) + '</span></li>'; }).join('');
  }
}
const FP_ETATS = { muet: 'le poste ne répond pas à cette question', refuse: 'le poste n’a pas pris ce réglage', 'ecrit-sans-lecture': 'écrit : le poste ne permet pas de le relire', 'sans-lecture': 'ce réglage ne se relit pas', attente: 'pas encore lu' };
function fpValeur(f, v, etat) {
  const k = g('fp-grille').parentNode.querySelector('[data-f="' + f.id + '"]');
  if (!k) return;
  const val = k.querySelector('[data-val]');
  if (val) val.textContent = (f.type === 'interrupteur' && f.ecriture) ? (v == null ? '—' : v ? 'oui' : 'non') : fpAffiche(f, v);
  const sw = k.querySelector('[data-sw]'); if (sw) sw.setAttribute('aria-checked', String(!!v));
  const rg = k.querySelector('[data-rg]'); if (rg && v != null && !FP.edite[f.id]) rg.value = v;
  k.querySelectorAll('[data-ch]').forEach(function (b) { b.setAttribute('aria-pressed', String(v != null && Number(b.dataset.ch) === v)); });
  const br = k.querySelector('[data-barre]'); if (br) br.parentNode.style.setProperty('--n', (v == null ? 0 : Math.round(100 * (v - f.min) / Math.max(1, f.max - f.min))) + '%');
  k.dataset.etat = etat || '';
  const fe = k.querySelector('[data-fe]');
  if (fe && !FP.erreur[f.id]) {
    const pl = FP.T && FP.T.plafonds && FP.T.plafonds[f.id];
    fe.textContent = FP_ETATS[etat] || (pl != null ? 'plafond de la bande : ' + fpAffiche(f, pl) : '');
  }
}
FP.erreur = {};
function fpTete() {
  const T = FP.T; if (!T) return;
  g('fp-nom').textContent = T.libelle || 'Poste';
  const e = g('fp-etat'), sans = !(T.groupes || []).length;
  e.textContent = sans ? '' : (T.indisponible ? T.indisponible : (T.simule ? 'poste simulé · valeurs lues et relues' : 'valeurs lues sur le poste, relues après chaque écriture'));
  e.className = 'fp-etat ' + (T.indisponible ? 'warn' : 'ok');
}
function fpCharge(complet) {
  const mien = ++FP.vers;
  return fetch(fpUrl(complet)).then(function (r) { return r.json(); }).then(function (r) {
    if (mien !== FP.vers || !r || r.ok === false) return;
    // Another rig connected since the last full read (TS-2000 → IC-9700): its own functions, name and groups, read afresh.
    if (!complet && FP.T && (r.poste !== FP.T.poste || !!r.simule !== !!FP.T.simule)) return fpCharge(true);
    if (complet || !FP.T) {
      FP.T = r;
      const gs = r.groupes.map(function (x) { return x.id; });
      if (!FP.actif || gs.indexOf(FP.actif) < 0) {
        const avant = FP.actif;
        FP.actif = gs.indexOf('recepteur') >= 0 ? 'recepteur' : (gs[0] || '');
        if (FP.actif && FP.actif !== avant) return fpCharge(true);
      }
      fpOnglets(); fpTete(); fpGrille();
    } else {
      FP.T.connecte = r.connecte; FP.T.indisponible = r.indisponible; FP.T.plafonds = r.plafonds; fpTete();
      const m = fpMap();
      (r.fonctions || []).forEach(function (x) { const f = m[x.id]; if (f) { f.valeur = x.valeur; f.etat = x.etat; fpValeur(f, x.valeur, x.etat); } });
    }
  }).catch(function () {});
}
function fpEcris(f, v) {
  const k = g('fp-grille').querySelector('[data-f="' + f.id + '"]');
  if (k) k.dataset.etat = 'attente';
  delete FP.erreur[f.id];
  const u = (f.emission ? 'api/poste/fonction/emission' : 'api/poste/fonction') + '?id=' + encodeURIComponent(f.id) + '&v=' + encodeURIComponent(String(v));
  return fetch(u, { method: 'POST' }).then(function (r) { return r.json(); }).then(function (r) {
    delete FP.edite[f.id];
    if (r.valeur !== undefined) { f.valeur = r.valeur; fpValeur(f, r.valeur, r.etat); }
    if (!r.ok && k) {
      k.dataset.etat = r.etat || 'refuse';
      const fe = k.querySelector('[data-fe]');
      if (fe) { FP.erreur[f.id] = true; fe.textContent = msgRaison(r); }
    }
  }).catch(function () { delete FP.edite[f.id]; if (k) { k.dataset.etat = 'refuse'; const fe = k.querySelector('[data-fe]'); if (fe) { FP.erreur[f.id] = true; fe.textContent = 'pas de réponse de SatMe-PC'; } } });
}
g('fp-groupes').addEventListener('click', function (ev) {
  const b = ev.target.closest('[data-fg]'); if (!b) return;
  FP.actif = b.dataset.fg; FP.erreur = {}; fpOnglets(); fpGrille(); fpCharge(true);
});
g('fp-grille').addEventListener('click', function (ev) {
  const kk = ev.target.closest('[data-f]'); if (!kk) return;
  const f = fpMap()[kk.dataset.f]; if (!f) return;
  const sw = ev.target.closest('[data-sw]'), ch = ev.target.closest('[data-ch]'), ac = ev.target.closest('[data-act]');
  if (sw) fpEcris(f, sw.getAttribute('aria-checked') === 'true' ? 0 : 1);
  else if (ch) fpEcris(f, Number(ch.dataset.ch));
  else if (ac) fpEcris(f, ac.dataset.act === 'num' ? Number(kk.querySelector('[data-num]').value) : Number(ac.dataset.act));
});
g('fp-grille').addEventListener('input', function (ev) {
  const r = ev.target.closest('[data-rg]'); if (!r) return;
  const f = fpMap()[r.closest('[data-f]').dataset.f]; if (!f) return;
  FP.edite[f.id] = true; r.closest('[data-f]').querySelector('[data-val]').textContent = fpAffiche(f, Number(r.value));
});
g('fp-grille').addEventListener('change', function (ev) {
  const r = ev.target.closest('[data-rg]'); if (!r) return;
  const f = fpMap()[r.closest('[data-f]').dataset.f]; if (f) fpEcris(f, Number(r.value));
});
"""

    /** The tab's view: the header with the rig's name, the help, the groups and the tiles. */
    val HTML: String get() = HTML_BRUT.replace("@@ICONE@@", IconesPc.svg("radio", "ico-reg")).replace("@@CADRAN@@", CadranPostePagePc.HTML)

    /** The script: the groups' icons (inline SVG) first, then the code. */
    val CODE: String get() {
        val groupes = mapOf("recepteur" to "radio", "filtres" to "tune", "dsp" to "graphic_eq", "cw" to "cw", "voix" to "mic", "memoires" to "save",
            "antenne" to "settings_input_antenna", "mesures" to "straighten", "emission" to "campaign")
        return "const FP_ICONES = " + org.json.JSONObject(groupes.mapValues { IconesPc.svg(it.value, "ico-reg") }).toString().replace("</", "<\\/") + ";\n" + CODE_BRUT
    }
}

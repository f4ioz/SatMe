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
 * SatMe-PC's page, getting around the Réglages: no panel taller than the
 * screen (sub-tabs over the cards of a long panel), a search field above the
 * list of panels that leads to the setting and lights it up, and sub-titles
 * short enough to be read whole.
 *
 * Nothing moves in the cards themselves: a sub-tab only hides the blocks of
 * the others with a class (`reg-hors`), never with `hidden`, which belongs
 * to each card's own logic.
 *
 * Kept apart from [PagePc] and inserted in it. Plain constants: no Kotlin
 * template in here, and the JS uses no template literals.
 */
object ReglagesNavPagePc {

    const val STYLE = """
  /* The list of panels: tight enough for the search field and 16 entries in 814 px, sub-titles whole on one line. */
  #v-reglages .reg-nav { gap:3px; }
  #v-reglages .reg-nav button { padding:4px 10px; }
  .reg-cherche { position:relative; flex:none; width:100%; margin-bottom:2px; }
  .reg-cherche svg { position:absolute; left:9px; top:50%; width:16px; height:16px; margin-top:-8px; fill:var(--texte-2); pointer-events:none; }
  .reg-cherche input { width:100%; box-sizing:border-box; padding:6px 8px 6px 30px; }
  .reg-nav.reg-en-recherche > button { display:none !important; }
  .reg-res { display:flex; flex-direction:column; gap:3px; min-width:0; width:100%; }
  #v-reglages .reg-res button b, #v-reglages .reg-res button small { white-space:normal; overflow:visible; overflow-wrap:anywhere; }
  #v-reglages .reg-res button.sel { border-color:var(--rx); }
  .reg-rien { padding:8px 10px; color:var(--texte-2); font-size:var(--fs-s); }
  /* Sub-tabs of a long panel. */
  .reg-sous { grid-column:1 / -1; margin:0 0 2px; }
  .carte > .reg-sous { margin:8px 0 6px; }
  #v-reglages .reg-sous button { padding:5px 12px; font-size:var(--fs-s); }
  .reg-hors { display:none !important; }
  .reg-sous:not([hidden]) ~ .ps-autres { border:0; padding:0; }
  .reg-sous:not([hidden]) ~ .ps-autres > summary { display:none; }
  /* The setting a search or a link led to. */
  .reg-trouve { border-radius:6px; animation:reg-trouve 3s ease-out 1; }
  @keyframes reg-trouve { 0%, 60% { box-shadow:0 0 0 3px var(--rx); background-color:color-mix(in srgb, var(--rx) 16%, transparent); } 100% { box-shadow:0 0 0 0 transparent; background-color:transparent; } }
  /* Modules: the long list in two columns (and two sub-tabs) rather than one tall strip. */
  #mod-liste { column-width:480px; column-gap:24px; }
  #mod-liste .mod-l { break-inside:avoid; margin-top:0; padding-top:7px; }
  /* Room for the cards: a panel's name and what it holds on one line, the station diagram a little tighter. */
  .reg-tete > div { display:flex; flex-wrap:wrap; align-items:baseline; gap:2px 12px; min-width:0; }
  #v-reglages .ps-schema { padding:8px 12px; }
  #v-reglages .ps-tete { margin-bottom:6px; }
  #v-reglages .ps-suite { margin-top:8px; padding:5px 10px; }
  #v-reglages .ps-n { padding:6px 4px 4px; }
  #v-reglages .ps-i { width:34px; height:34px; }
  #ms-texte { min-height:86px; }
"""

    const val SCRIPT = """
// Réglages: sub-tabs for the long panels, search, short sub-titles (ReglagesNavPagePc).
var REG_COURT = { station: 'Indicatif, locator, horizon', modules: 'Ce qui t’intéresse, profils', materiel: 'CAT, son, rotor, polarisation',
  satellites: 'Éléments, fréquences, AMSAT', interfaces: 'Lien, carnets, molette, boîtier', annonces: 'Passages, émission, voix',
  enligne: 'QRZ, Wavelog, skeds, site', commandes: 'Voix, Home Assistant', phonie: 'La voix entendue écrite', telephone: 'Réglages et contacts',
  accord: 'Loupe, vernier, calage', emission: 'PTT, minuterie, puissance', demarrage: 'Réseau, port, mises à jour', acces: 'Mot de passe, HTTPS',
  aide: 'Apparence, visites guidées', sauvegarde: 'Sauvegarder, restaurer' };
// The panels cut by hand. g: [name, selector of blocks]; fixe: stays above the sub-tabs; leve: a card taken out of a folded group to stand as a block;
// carte: one card cut at its inner titles; liste: a list the page redraws, its lines sorted by rang().
var REG_SOUS = {
  modules: { liste: '#mod-liste', noms: ['Avec un onglet', 'Sans onglet'], rang: function (l) {
    var c = l.querySelector('input[data-m]'), m = c && MOD && MOD.modules.filter(function (x) { return x.id === c.dataset.m; })[0];
    return m && m.onglets && m.onglets.length ? 0 : 1; } },
  materiel: { fixe: '#ps-schema', leve: '#cv-carte', g: [['Poste, CAT et son', '#ps-bloc-poste'], ['Rotor et polarisation', '#ps-rang2'], ['Convertisseurs', '#cv-carte'], ['Autres appareils', '#ps-autres']] },
  interfaces: { g: [['Suivi et carnets', '#lien-carte, #rig-carte'], ['Horloge', '#hz-carte'], ['Bande LED', '#yl-carte'], ['Molette et RC-28', '#mol-carte, #rc-carte'], ['Boîtier de touches', '#bn3-carte']] },
  phonie: { carte: '#phr-carte', noms: ['Transcription', 'Traduction', 'Traduction parlée'] }
};
var REG_RES = [], REG_T = 0, REG_T2 = 0, REG_DERNIER = '';
function regSec(cat) { return document.querySelector('#reg-corps .reg-sec[data-cat="' + cat + '"]'); }
/** Shown by the page's own rules (whatever the sub-tab). */
function regVu(e) {
  if (e.hidden || e.classList.contains('mod-off')) return false;
  if (e.classList.contains('carte')) return true;
  var c = e.querySelectorAll('.carte'); if (!c.length) return true;
  return [].some.call(c, function (k) { return !k.hidden && !k.classList.contains('mod-off'); });
}
/** A card's title without its badges. */
function regTitre(k) {
  var t = k.querySelector('.t'); if (!t) return '';
  var s = [].filter.call(t.childNodes, function (n) { return n.nodeType === 3; }).map(function (n) { return n.textContent; }).join(' ').replace(/\s+/g, ' ').trim();
  return (s || t.textContent.replace(/\s+/g, ' ').trim()).replace(/\s*\(.*\)\s*$/, '');
}
function regEls(x) { return x.f ? x.f() : x.els; }
function regSousPose(sec, gr, hote, avant, auto) {
  var bar = document.createElement('div'); bar.className = 'st-nav reg-sous'; bar.setAttribute('role', 'tablist');
  bar.innerHTML = gr.map(function (x, i) { return '<button type="button" role="tab" data-i="' + i + '" onclick="regSousClic(this)">' + esc(x.nom) + '</button>'; }).join('');
  hote.insertBefore(bar, avant);
  sec._rg = { gr: gr, bar: bar, auto: !!auto };
}
/** The hand-cut panels get their sub-tabs, once. */
function regSousMonte(sec) {
  if (sec._rg !== undefined) return;
  sec._rg = null;
  var cfg = REG_SOUS[sec.dataset.cat]; if (!cfg) return;
  var gr = [], cur = null;
  if (cfg.liste) {
    var li = sec.querySelector(cfg.liste); if (!li) return;
    cfg.noms.forEach(function (n, i) { gr.push({ nom: n, f: function () { return [].filter.call(li.children, function (l) { return cfg.rang(l) === i; }); } }); });
    regSousPose(sec, gr, li.parentNode, li);
    // Redrawn by the page: sorted again before the next paint.
    new MutationObserver(function () { regSousMaj(sec); }).observe(li, { childList: true });
    return;
  }
  if (cfg.carte) {
    var k = sec.querySelector(cfg.carte); if (!k || k.children.length < 3) return;
    [].forEach.call(k.children, function (e, i) {
      if (!i) return;
      var t = e.classList.contains('t') || (e.firstElementChild && e.firstElementChild.classList.contains('t'));
      if (!cur || t) { cur = { nom: cfg.noms[gr.length] || regTitre(e) || 'Suite', els: [] }; gr.push(cur); }
      cur.els.push(e);
    });
    regSousPose(sec, gr, k, k.children[1]);
    return;
  }
  var zone = sec.querySelector('.reg-cartes'), pris = [], leve = cfg.leve && sec.querySelector(cfg.leve);
  if (leve && leve.parentNode !== zone && sec.querySelector('#ps-autres')) zone.insertBefore(leve, sec.querySelector('#ps-autres'));
  var libres = [].filter.call(zone.children, function (e) { return !(cfg.fixe && e.matches(cfg.fixe)); });
  cfg.g.forEach(function (d) {
    var els = libres.filter(function (e) { return e.matches(d[1]); });
    pris = pris.concat(els); gr.push({ nom: d[0], els: els });
  });
  // A block no group names stays reachable: with the last group.
  libres.forEach(function (e) { if (pris.indexOf(e) < 0) gr[gr.length - 1].els.push(e); });
  if (libres.length) regSousPose(sec, gr, zone, libres[0]);
}
/** Any other panel taller than its frame: its cards dealt into as few sub-tabs as fit, by measure. */
function regSousAuto(sec) {
  if (!sec || sec.hidden || sec._rg || REG_SOUS[sec.dataset.cat]) return;
  var corps = g('reg-corps');
  if (!/auto|scroll/.test(getComputedStyle(corps).overflowY) || sec.offsetHeight <= corps.clientHeight) return;
  var zone = sec.querySelector('.reg-cartes'); if (!zone) return;
  var blocs = [].filter.call(zone.children, regVu); if (blocs.length < 2) return;
  var lots = [], cur = [];
  blocs.forEach(function (b) {
    blocs.forEach(function (x) { x.classList.toggle('reg-hors', x !== b && cur.indexOf(x) < 0); });
    if (cur.length && sec.offsetHeight + 44 > corps.clientHeight) { lots.push(cur); cur = [b]; } else cur.push(b);
  });
  lots.push(cur);
  blocs.forEach(function (x) { x.classList.remove('reg-hors'); });
  if (lots.length < 2) return;
  var gr = lots.map(function (l) { return { nom: l.map(regTitre).filter(Boolean).join(' · ') || 'Suite', els: l }; });
  [].forEach.call(zone.children, function (e) { if (blocs.indexOf(e) < 0) gr[gr.length - 1].els.push(e); });
  regSousPose(sec, gr, zone, zone.firstChild, true);
  regSousMaj(sec, 0);
}
function regSousDefait(sec) {
  var r = sec._rg; if (!r) return;
  r.gr.forEach(function (x) { x.els.forEach(function (e) { e.classList.remove('reg-hors'); }); });
  r.bar.remove(); sec._rg = null;
}
/** Shows sub-tab i (or the one in place); a sub-tab with nothing in it leaves the bar, a single one left hides the bar. */
function regSousMaj(sec, i) {
  var r = sec && sec._rg; if (!r) return;
  var vus = r.gr.map(function (x) { return regEls(x).some(regVu); }), n = vus.filter(Boolean).length;
  if (i === undefined) i = r.i;
  if (i === undefined) { i = 0; try { var m = localStorage.getItem('reglages-sous-' + sec.dataset.cat); r.gr.forEach(function (x, j) { if (x.nom === m) i = j; }); } catch (x) {} }
  if (!vus[i]) i = Math.max(0, vus.indexOf(true));
  r.i = i;
  if (r.bar.hidden !== (n < 2)) r.bar.hidden = n < 2;
  r.gr.forEach(function (x, j) {
    var hors = n >= 2 && j !== i, b = r.bar.children[j];
    regEls(x).forEach(function (e) {
      if (e.classList.contains('reg-hors') !== hors) e.classList.toggle('reg-hors', hors);
      if (!hors && n >= 2 && e.tagName === 'DETAILS' && e.classList.contains('ps-autres') && !e.open) e.open = true;
    });
    if (b.hidden !== !vus[j]) b.hidden = !vus[j];
    b.classList.toggle('actif', j === i); b.setAttribute('aria-selected', j === i ? 'true' : 'false');
  });
}
function regSousClic(b) {
  var sec = b.closest('.reg-sec'); if (!sec || !sec._rg) return;
  regSousMaj(sec, +b.dataset.i);
  try { localStorage.setItem('reglages-sous-' + sec.dataset.cat, sec._rg.gr[sec._rg.i].nom); } catch (x) {}
  g('reg-corps').scrollTop = 0;
}
function regSousVue() { try { regSousMaj(regSec(catReg)); } catch (x) {} }
/** After a panel is shown. */
function regApres(id) {
  var sec = regSec(id); if (!sec) return;
  regSousMonte(sec); regSousMaj(sec);
  if (REG_DERNIER !== id) { REG_DERNIER = id; g('reg-corps').scrollTop = 0; }
  regSousAuto(sec);
  // What a panel loads when shown may make it taller.
  clearTimeout(REG_T2); REG_T2 = setTimeout(function () { if (catReg === id && !g('v-reglages').hidden) regSousAuto(regSec(id)); }, 800);
}
/** The sub-tab holding e comes forward. */
function regOuvre(e) {
  var sec = e.closest('.reg-sec'), r = sec && sec._rg, j = -1; if (!r) return;
  r.gr.forEach(function (x, i) { if (regEls(x).some(function (el) { return el === e || el.contains(e); })) j = i; });
  if (j >= 0 && j !== r.i) regSousMaj(sec, j);
}
// A link elsewhere in the page that scrolls to a setting (station diagram, guided set-up, sound assistant) reaches it under its sub-tab too.
var REG_DEFILE = window.REG_DEFILE || Element.prototype.scrollIntoView;
Element.prototype.scrollIntoView = function (o) {
  try { if (this.closest('#reg-corps .reg-hors')) regOuvre(this); } catch (x) {}
  return REG_DEFILE.call(this, o);
};
/** To a setting: its sub-tab, its folded part opened, in view, lit for a moment. */
function regVers(e) {
  regOuvre(e);
  for (var d = e.parentElement; d && d.id !== 'reg-corps'; d = d.parentElement) if (d.tagName === 'DETAILS') d.open = true;
  // A help text folded behind its « ? »: its card instead.
  while (e.parentElement && e.id !== 'reg-corps' && e.checkVisibility && !e.checkVisibility()) e = e.parentElement;
  REG_DEFILE.call(e, { block: 'center' });
  [].forEach.call(document.querySelectorAll('#reg-corps .reg-trouve'), function (x) { x.classList.remove('reg-trouve'); });
  void e.offsetWidth; e.classList.add('reg-trouve');
  setTimeout(function () { e.classList.remove('reg-trouve'); }, 3100);
}
/** The list of panels gets its search field and its short sub-titles, once. */
function regNavPret() {
  var nav = g('reg-nav'); if (g('reg-q')) return;
  CATS_REG.forEach(function (c) { var s = nav.querySelector('button[data-cat="' + c.id + '"] small'); if (s && REG_COURT[c.id]) s.textContent = REG_COURT[c.id]; });
  var d = document.createElement('div'); d.className = 'reg-cherche';
  d.innerHTML = REG_LOUPE + '<input id="reg-q" type="search" autocomplete="off" spellcheck="false" placeholder="Chercher un réglage…" aria-label="Chercher un réglage" title="Un ou plusieurs mots : port, locator, mot de passe… Entrée : le premier résultat. Échap : effacer." oninput="regCherche()" onkeydown="regChercheTouche(event)">';
  var l = document.createElement('div'); l.id = 'reg-res'; l.className = 'reg-res'; l.hidden = true; l.setAttribute('aria-live', 'polite');
  nav.insertBefore(l, nav.firstChild); nav.insertBefore(d, l);
  new MutationObserver(function () { clearTimeout(REG_T); REG_T = setTimeout(regSousVue, 150); })
    .observe(g('reg-corps'), { subtree: true, attributes: true, attributeFilter: ['hidden'] });
  window.addEventListener('resize', function () {
    clearTimeout(REG_T2); REG_T2 = setTimeout(function () {
      var sec = regSec(catReg); if (!sec || g('v-reglages').hidden) return;
      if (sec._rg && sec._rg.auto) regSousDefait(sec);
      regSousAuto(sec);
    }, 300);
  });
}
/** Inside a card or a panel, not hidden by the page's own rules. */
function regDansVu(e, haut) {
  for (; e && e !== haut; e = e.parentElement) if (e.hidden || e.classList.contains('mod-off')) return false;
  return true;
}
/** What is read on e: its text without the choices of its lists, else what its empty field shows. */
function regNom(e) {
  var t = [], w = document.createTreeWalker(e, NodeFilter.SHOW_TEXT), n;
  while ((n = w.nextNode())) if (!n.parentElement.closest('select, textarea, button.q, .reg-sous, script, style')) t.push(n.textContent);
  return (t.join(' ') + ' ' + (e.getAttribute('placeholder') || '')).replace(/\s+/g, ' ').trim();
}
/** Everything e says, tooltips, list choices and empty-field hints included. */
function regTexte(e) {
  return e.textContent + ' ' + (e.title || '') + ' ' + (e.getAttribute('placeholder') || '') + ' ' +
    [].map.call(e.querySelectorAll('[placeholder], [title]'), function (x) { return (x.getAttribute('placeholder') || '') + ' ' + (x.title || ''); }).join(' ');
}
/** A long text: the words around the first one found. */
function regExtrait(nom, mots) {
  if (nom.length <= 70) return nom;
  var plat = sansAccent(nom), d = Math.min.apply(null, mots.map(function (m) { return plat.indexOf(m); }).filter(function (x) { return x >= 0; }).concat([nom.length]));
  d = d >= nom.length || d < 40 ? 0 : nom.lastIndexOf(' ', d - 20) + 1;
  return (d ? '… ' : '') + nom.slice(d, d + 68) + ' …';
}
function regCherche() {
  var mots = sansAccent(g('reg-q').value).split(/\s+/).filter(Boolean), nav = g('reg-nav'), res = g('reg-res');
  nav.classList.toggle('reg-en-recherche', !!mots.length); res.hidden = !mots.length;
  REG_RES = [];
  if (!mots.length) { res.innerHTML = ''; return; }
  var a = function (t, m) { return t.indexOf(m) >= 0; }, l = [], vus = {};
  var pose = function (p, c, e, nom, ou) { var cle = nom + '|' + ou; if (!nom || vus[cle]) return; vus[cle] = 1; l.push({ p: p, n: l.length, cat: c.id, e: e, nom: nom, ou: ou }); };
  CATS_REG.forEach(function (c) {
    var b = nav.querySelector('button[data-cat="' + c.id + '"]'), sec = regSec(c.id);
    if (!sec || !b || b.hidden) return;
    var tc = sansAccent(c.nom + ' ' + c.desc);
    if (mots.every(function (m) { return a(tc, m); })) pose(0, c, null, c.nom, 'Panneau');
    [].forEach.call(sec.querySelectorAll('.carte'), function (k) {
      if (!regDansVu(k, sec)) return;
      var titre = regTitre(k), tk = sansAccent(titre);
      if (mots.every(function (m) { return a(tk, m); })) pose(1, c, k, titre, c.nom);
      var ici = [];
      [].forEach.call(k.querySelectorAll('.t, label, .ligne, summary, button, th, input, select, textarea, .aide, .aide-texte, .petit'), function (e) {
        if (e === k.firstElementChild || e.type === 'hidden' || e.closest('.reg-sous, button.q') || !regDansVu(e, k)) return;
        var te = sansAccent(regTexte(e));
        if (mots.some(function (m) { return a(te, m); }) && mots.every(function (m) { return a(te, m) || a(tk, m); })) ici.push(e);
      });
      // The innermost match only: the row's button or field rather than the whole row.
      ici.filter(function (e) { return !ici.some(function (f) { return f !== e && e.contains(f); }); }).forEach(function (e) {
        // A small caption or a field stands for its row.
        var rang = e.matches('button, summary, th, .t') ? null : e.closest('.ligne, label'), lu = regNom(e), tv = sansAccent(lu);
        if (rang && !k.contains(rang)) rang = null;
        var nom = lu.length > 2 ? lu : (rang && regNom(rang).length > 2 ? regNom(rang) : (e.title || e.getAttribute('aria-label') || lu || titre));
        // First what is read on the setting itself, then what only its tooltip or its list says, then the help texts.
        var p = !mots.every(function (m) { return a(tv, m) || a(tk, m); }) ? 4 : /aide|petit/.test(e.className) && !rang && !e.matches('button, summary') ? 5 : 2;
        pose(p, c, e.matches('input, select, textarea') || !rang ? e : rang, regExtrait(nom, mots), c.nom + ' › ' + titre);
      });
    });
  });
  l.sort(function (x, y) { return x.p - y.p || x.n - y.n; });
  REG_RES = l.slice(0, 12);
  res.innerHTML = REG_RES.length ? REG_RES.map(function (r, i) {
    return '<button type="button"' + (i ? '' : ' class="sel"') + ' onclick="regVa(' + i + ')"><span><b>' + esc(r.nom) + '</b><small>' + esc(r.ou) + '</small></span></button>';
  }).join('') + (l.length > REG_RES.length ? '<div class="reg-rien">' + (l.length - REG_RES.length) + ' autres : précise avec un mot de plus.</div>' : '')
    : '<div class="reg-rien">Rien trouvé. Essaie un autre mot, ou Ctrl K pour chercher dans toute la page.</div>';
}
function regChercheTouche(ev) {
  if (ev.key === 'Enter' && REG_RES.length) { ev.preventDefault(); regVa(0); }
  else if (ev.key === 'Escape' && g('reg-q').value) { ev.preventDefault(); ev.stopPropagation(); g('reg-q').value = ''; regCherche(); }
}
function regVa(i) {
  var r = REG_RES[i]; if (!r) return;
  montreReglages(r.cat);
  if (r.e) setTimeout(function () { regVers(r.e); }, 60);
}
"""
}

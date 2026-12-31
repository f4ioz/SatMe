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
 * The QO-100 cockpit's right column held on one screen, and the small
 * scrollbars of the DATV and FT8/FT4 tabs removed.
 *
 * The column stacks the transmit panels (IC-9700, Pluto), VARA SAT, the log's
 * entry and the sub-tabs (Calage, Qualité…). Each folds to its title by the
 * button there (kept per browser); when they do not all fit, the least useful
 * ones fold by themselves, in this order: VARA SAT stopped, a Pluto panel that
 * cannot transmit, the sub-tabs (their row of buttons stays), the Pluto panel,
 * the IC-9700 panel, the entry. Never folded by itself: the card just opened,
 * the one holding the keyboard, a panel that transmits (it unfolds at once).
 * The help card lies over the column instead of pushing it down.
 *
 * Nothing here transmits, nor touches a guard: only what is shown changes.
 */
object CockpitQoPagePc {

    const val STYLE = """
  .tqc-b { display:none; }
  /* The fold button: a bare chevron before the title (it takes no line of its own), its click area wider than its drawing. */
  #v-qo100 .tq-cote .tqc-b { display:inline-flex; order:-1; position:relative; min-width:0; min-height:0; padding:0 3px; border:0; background:transparent; font-size:14px; }
  #v-qo100 .tq-cote .tqc-b::after { content:''; position:absolute; inset:-7px -5px; }
  /* Folded: the title on one line, what does not fit cut off. */
  #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child { flex-wrap:nowrap; overflow:hidden; white-space:nowrap; }
  #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child > * { flex:none; }
  /* Its state and its profile give way (cut with an ellipsis) rather than push the title out of the card. */
  #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child > .ptx-etat, #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child > .petit { flex:0 1 auto; min-width:0; overflow:hidden; text-overflow:ellipsis; }
  #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child > .petit:empty { display:none; }
  #v-qo100 .tq-cote .carte.tqc-plie > :not(:first-child) { display:none !important; }
  #v-qo100 .tq-cote .carte.tqc-plie { padding-bottom:8px; }
  #v-qo100 .tq-cote .carte.tqc-plie > .t:first-child { margin-bottom:0; }
  #v-qo100 .tq-cote .st.tqc-plie > .st-pan { display:none !important; }
  #v-qo100 .tq-cote .st.tqc-plie > .st-nav { margin-bottom:0; }
  #v-qo100 .tq-cote .st.tqc-plie > .st-nav button.actif { border-color:var(--bord); color:var(--gris); background:var(--carte); }
  @media (min-width:1101px) and (min-height:600px) {
    #v-qo100 .tq-cote { position:relative; }
    #v-qo100 .tq-cote .carte { margin-bottom:6px; }
    #v-qo100 .tq-cote .st { min-height:190px; }
    #v-qo100 .tq-cote .st.tqc-plie { flex:none; min-height:0; }
    #v-qo100 .tq-cote #tq-aide:not([hidden]) { position:absolute; left:0; right:0; top:0; z-index:6; margin:0; background:var(--s2); box-shadow:var(--ombre-pop); }
  }
  /* DATV, « Réception »: the two folded settings on one line, the cards a little closer: no scrollbar for a few pixels. */
  #v-datv .dq-plus { display:flex; flex-wrap:wrap; gap:0 16px; }
  #v-datv .dq-plus > details[open] { flex-basis:100%; }
  #v-datv #d-p-rx > .carte { margin-bottom:6px; padding-top:7px; padding-bottom:7px; }
  #v-datv #d-p-rx > .carte > .ligne { margin-top:4px; }
  /* FT8/FT4, « Qui appeler maintenant »: the sort and the filters go under the title instead of pushing the tab wider. */
  .f8 .f8-opport-boite > .paire.f8-t { flex-wrap:wrap; gap:4px 6px; }
"""

    const val SCRIPT = """
// ------------------------------------------------------------------ QO-100 cockpit: the right column on one screen
(function () {
  var CLE = 'tq-plis', ordre = ['vara-carte', 'btx', 'st', 'ptx', 'c-saisie'], auto = {}, dernier = '', vu = '';
  function lit() { try { return JSON.parse(localStorage.getItem(CLE) || '{}') || {}; } catch (x) { return {}; } }
  var voulu = lit();
  function col() { return document.querySelector('#v-qo100 .tq-cote'); }
  function el(k) { var c = col(); if (!c) return null; if (k === 'st') return c.querySelector('.st'); var e = document.getElementById(k); return e && c.contains(e) ? e : null; }
  function emet(k) { return (k === 'ptx' && typeof PX !== 'undefined' && !!PX && !!PX.emet) || (k === 'btx' && typeof BX !== 'undefined' && !!BX && !!BX.emet); }
  function plie(k) { return !emet(k) && !!(voulu[k] || auto[k]); }
  function rend() {
    ordre.forEach(function (k) {
      var e = el(k); if (!e) return;
      var p = plie(k);
      if (e.classList.contains('tqc-plie') !== p) e.classList.toggle('tqc-plie', p);
      var b = e.querySelector('.tqc-b');
      if (b) { var t = (p ? 'Déplier' : 'Replier') + ' : ' + b.dataset.nom; b.setAttribute('aria-expanded', String(!p)); if (b.title !== t) { b.title = t; b.setAttribute('aria-label', t); } }
    });
  }
  function bascule(k) {
    if (plie(k)) { voulu[k] = false; auto[k] = false; dernier = k; }
    else {
      if (emet(k)) return;
      voulu[k] = true; if (dernier === k) dernier = '';
      // A folded panel does not keep the keyboard (the space bar is its PTT).
      var e = el(k), a = document.activeElement; if (e && a && e.contains(a) && a.blur) a.blur();
    }
    try { localStorage.setItem(CLE, JSON.stringify(voulu)); } catch (x) {}
    vu = ''; ajuste();
  }
  /** The fold buttons, in the cards' titles (put back if a title was redrawn). */
  function boutons() {
    [['vara-carte', 'VARA SAT'], ['btx', 'Émission Pluto'], ['ptx', 'Émission IC-9700'], ['c-saisie', 'Nouveau contact']].forEach(function (x) {
      var e = document.getElementById(x[0]), t = e && e.firstElementChild;
      if (!t || t.querySelector('.tqc-b')) return;
      var b = document.createElement('button'); b.type = 'button'; b.className = 'pli-b tqc-b'; b.dataset.nom = x[1]; b.innerHTML = '<span class="pli-chev">▾</span>';
      b.onclick = function (ev) { ev.stopPropagation(); bascule(x[0]); };
      t.appendChild(b);
    });
  }
  function deborde(c) { return c.scrollHeight > c.clientHeight + 1; }
  function libre(k) {
    var e = el(k), a = document.activeElement;
    return !!e && !e.hidden && e.getClientRects().length > 0 && !plie(k) && !emet(k) && k !== dernier && !(a && a !== document.body && e.contains(a));
  }
  /** VARA SAT stopped, a Pluto panel that cannot transmit: the first to fold. */
  function inutile(k) {
    if (k === 'vara-carte') { var s = document.getElementById('vara-stop'); return !s || s.hidden; }
    if (k === 'btx') return typeof BX === 'undefined' || !BX || !BX.pret;
    return false;
  }
  /** What the fit depends on: nothing is measured again while it has not changed. */
  function signature(c) {
    var a = document.activeElement;
    return c.clientHeight + '|' + c.scrollHeight + '|' + dernier + '|' + (a && a.id || '') + '|' + ordre.map(function (k) { var e = el(k); return e ? (e.hidden ? 'x' : e.offsetHeight) + (emet(k) ? 'e' : '') + (inutile(k) ? 'i' : '') : '-'; }).join(',');
  }
  function ajuste() {
    var c = col(), v = document.getElementById('v-qo100');
    if (!c || !v || v.hidden) return;
    boutons(); rend();
    if (getComputedStyle(c).overflowY !== 'auto') { if (Object.keys(auto).some(function (k) { return auto[k]; })) { auto = {}; rend(); } return; }
    if (signature(c) === vu) return;
    var essais = ordre.filter(inutile).concat(ordre);
    for (var i = 0; i < essais.length && deborde(c); i++) if (libre(essais[i])) { auto[essais[i]] = true; rend(); }
    // What was folded by itself comes back as soon as it fits again, the most useful first.
    ordre.slice().reverse().forEach(function (k) {
      if (!auto[k] || voulu[k]) return;
      auto[k] = false; rend();
      if (deborde(c)) { auto[k] = true; rend(); }
    });
    vu = signature(c);
  }
  /** A card asked for from elsewhere (a callsign picked in a decoder goes to the entry): unfolded. */
  window.tqcOuvre = function (k) { if (plie(k)) { voulu[k] = false; auto[k] = false; dernier = k; vu = ''; ajuste(); } };
  document.addEventListener('DOMContentLoaded', function () {
    var c = col(); if (!c) return;
    // The sub-tabs: a click on the open one folds it to its row of buttons, any other click opens.
    var nav = c.querySelector('.st > .st-nav');
    if (nav) nav.addEventListener('click', function (ev) {
      var b = ev.target.closest && ev.target.closest('button[data-p]'); if (!b) return;
      if (plie('st')) { voulu.st = false; auto.st = false; dernier = 'st'; }
      else if (b.classList.contains('actif')) { voulu.st = true; if (dernier === 'st') dernier = ''; }
      else return;
      try { localStorage.setItem(CLE, JSON.stringify(voulu)); } catch (x) {}
      vu = ''; setTimeout(ajuste, 0);
    }, true);
    window.addEventListener('resize', function () { vu = ''; ajuste(); });
    setInterval(ajuste, 700);
    ajuste();
  });
})();
"""

    /**
     * The style and the script, set at the end of the QO-100 view. The script carries an identifier:
     * the page's own « <script> » stays the only bare one (the phone's wrapping replaces each of them).
     */
    const val BLOC = "<style>$STYLE</style><script id=\"tqc-colonne\">$SCRIPT</script>"
}

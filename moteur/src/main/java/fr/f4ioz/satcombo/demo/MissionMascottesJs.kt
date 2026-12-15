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
 * The trio of mascots in the page: Gamma, Kepler and Doppler, as drawn on the author's site (its `mascottes.js` and
 * `mascottes.css`: the same shapes, colours, moods and moves, in the same 64-unit square; [fr.f4ioz.satcombo.pc.MascottesBoitier]
 * is the Java2D copy of the same drawings). Our own characters: nothing to credit. Only the drawings and Doppler's
 * sliding words are here; who says what is the caller's ([MissionJs]). They only talk: nothing here presses anything.
 */
object MissionMascottesJs {

    const val CSS = """
  /* ---------------------------------------------------------------- the trio of mascots (the site's mascottes.css) */
  .ma-svg { --ma-gamma:#4FC3FF; --ma-gamma-bord:#2A7FAF; --ma-visage:#0B1730; --ma-or:#FFC94D; --ma-rose:#FF6FAE;
    --ma-kepler:#F2B544; --ma-kepler-bord:#B07A1A; --ma-panneau:#2D4FA8; --ma-panneau-ligne:#8FB0FF;
    --ma-doppler:#FF7A59; --ma-doppler-bord:#C24E33; --ma-casque:#2B2F45; --ma-bleu:#4F8BFF; --ma-rouge:#FF5A5A; --ma-dim:#9AA8BA; }
  .ma-svg { width:64px; height:64px; overflow:visible; display:block; }
  .ma-oeil { fill:#fff; } .ma-reflet, .ma-pupille { fill:var(--ma-visage); }
  .ma-trait { fill:none; stroke:#fff; stroke-width:1.8; stroke-linecap:round; }
  .ma-bouche { fill:none; stroke:var(--ma-or); stroke-width:2.4; stroke-linecap:round; }
  .ma-bouche-pleine { fill:#2A0F1E; stroke:var(--ma-or); stroke-width:1.6; stroke-linejoin:round; }
  .ma-signe { font:900 13px system-ui, sans-serif; fill:var(--ma-or); }
  .ma-z text { font:800 8px system-ui, sans-serif; fill:var(--ma-dim); }
  .ma-eclats path { stroke:var(--ma-or); stroke-width:1.8; stroke-linecap:round; fill:none; }
  .ma-gamma .g-corps { fill:var(--ma-gamma); stroke:var(--ma-gamma-bord); stroke-width:1.5; }
  .ma-gamma .g-visage { fill:var(--ma-visage); }
  .ma-gamma .g-joue { fill:var(--ma-rose); opacity:.7; }
  .ma-gamma .g-ant { stroke:var(--ma-gamma-bord); stroke-width:2.5; stroke-linecap:round; }
  .ma-gamma .g-boule { fill:var(--ma-rose); }
  .ma-gamma .g-lettre { font:900 12px system-ui, sans-serif; fill:var(--ma-visage); }
  .ma-gamma .g-bras { fill:none; stroke:var(--ma-gamma); stroke-width:3; stroke-linecap:round; }
  .ma-gamma[data-humeur="oups"] .g-visage { fill:#3A0F22; }
  .ma-kepler .k-corps { fill:var(--ma-kepler); stroke:var(--ma-kepler-bord); stroke-width:1.5; }
  .ma-kepler .k-feuille { fill:none; stroke:#FFE3A3; stroke-width:1.4; opacity:.8; }
  .ma-kepler .k-visage { fill:var(--ma-visage); }
  .ma-kepler .k-panneau { fill:var(--ma-panneau); stroke:#1B3277; stroke-width:1; }
  .ma-kepler .k-grille { stroke:var(--ma-panneau-ligne); stroke-width:.7; opacity:.7; }
  .ma-kepler .k-mat, .ma-kepler .k-antenne, .ma-kepler .k-moignon, .ma-kepler .k-pied { fill:none; stroke:#8C99AD; stroke-width:2; stroke-linecap:round; stroke-linejoin:round; }
  .ma-kepler .k-bout { fill:var(--ma-rose); }
  .ma-kepler .k-lunettes circle, .ma-kepler .k-lunettes path { fill:none; stroke:#E8EEF6; stroke-width:1.3; }
  .ma-kepler .k-lettre { font:800 6.5px system-ui, sans-serif; fill:var(--ma-visage); }
  .ma-kepler .ma-bouche { stroke-width:1.9; }
  .ma-doppler .d-corps { fill:var(--ma-doppler); stroke:var(--ma-doppler-bord); stroke-width:1.5; }
  .ma-doppler .d-casque, .ma-doppler .d-micro { fill:none; stroke:var(--ma-casque); stroke-width:2.6; stroke-linecap:round; }
  .ma-doppler .d-ecouteur, .ma-doppler .d-micro-b { fill:var(--ma-casque); }
  .ma-doppler .d-meche { fill:none; stroke:var(--ma-doppler-bord); stroke-width:2.4; stroke-linecap:round; }
  .ma-doppler .d-joue { fill:var(--ma-rose); opacity:.75; }
  .ma-doppler .d-avant { fill:none; stroke:var(--ma-bleu); stroke-width:1.8; stroke-linecap:round; }
  .ma-doppler .d-arriere { fill:none; stroke:var(--ma-rouge); stroke-width:1.8; stroke-linecap:round; opacity:.85; }
  .ma-doppler .ma-oeil { fill:#fff; stroke:var(--ma-doppler-bord); stroke-width:.6; }
  .ma-doppler .ma-trait { stroke:var(--ma-visage); }
  .ma-doppler .ma-bouche { stroke:var(--ma-visage); stroke-width:2; }
  .ma-doppler .ma-bouche-pleine { fill:#5A1414; stroke:var(--ma-visage); }
  /* The moves: floating, a jump of joy, a laugh's shake, sleep's breath, the waves running out. */
  .ma-svg { animation:ma-flotte 3.4s ease-in-out infinite; transform-origin:50% 90%; }
  .ma-svg[data-humeur="content"] { animation:ma-saute .6s ease-out 2, ma-flotte 3.4s ease-in-out 1.2s infinite; }
  .ma-svg[data-humeur="rit"] { animation:ma-rit .25s ease-in-out 6, ma-flotte 3.4s ease-in-out 1.5s infinite; }
  .ma-svg[data-humeur="surpris"] { animation:ma-sursaut .45s ease-out; }
  .ma-svg[data-humeur="dort"] { animation:ma-souffle 3.8s ease-in-out infinite; }
  .ma-svg[data-humeur="oups"] { animation:ma-penche .5s ease-out; }
  .ma-svg[data-humeur="reflechit"] { animation:ma-penseur 2.6s ease-in-out infinite; }
  .ma-z text { animation:ma-z 2.4s ease-in-out infinite; } .ma-z text:nth-child(2) { animation-delay:.5s; } .ma-z text:nth-child(3) { animation-delay:1s; }
  .ma-gamma .g-boule { animation:ma-clignote 1.6s ease-in-out infinite; }
  .ma-doppler .d-avant { animation:ma-onde .9s ease-in-out infinite; } .ma-doppler .d-arriere { animation:ma-onde 1.8s ease-in-out infinite; }
  .ma-kepler .k-panneau { animation:ma-soleil 4s ease-in-out infinite; }
  @keyframes ma-flotte { 0%, 100% { transform:translateY(0); } 50% { transform:translateY(-3px); } }
  @keyframes ma-saute { 0%, 100% { transform:translateY(0); } 40% { transform:translateY(-9px) scale(1.04); } }
  @keyframes ma-rit { 0%, 100% { transform:rotate(0); } 50% { transform:rotate(-5deg) translateY(-1px); } }
  @keyframes ma-sursaut { 0% { transform:scale(1); } 35% { transform:translateY(-7px) scale(1.08, .95); } 100% { transform:none; } }
  @keyframes ma-souffle { 0%, 100% { transform:scale(1, 1); } 50% { transform:scale(1.03, .97); } }
  @keyframes ma-penche { 30% { transform:rotate(-9deg); } 70% { transform:rotate(5deg); } }
  @keyframes ma-penseur { 0%, 100% { transform:rotate(0); } 50% { transform:rotate(4deg); } }
  @keyframes ma-z { 0% { opacity:0; transform:translateY(3px); } 40% { opacity:1; } 100% { opacity:0; transform:translateY(-5px); } }
  @keyframes ma-clignote { 0%, 100% { opacity:1; } 50% { opacity:.45; } }
  @keyframes ma-onde { 0%, 100% { opacity:.35; } 50% { opacity:1; } }
  @keyframes ma-soleil { 0%, 100% { filter:none; } 50% { filter:brightness(1.25); } }
  /* Doppler's sliding words: squeezed and bluer as it comes, stretched and redder as it goes. */
  .ma-sr { position:absolute; width:1px; height:1px; padding:0; margin:-1px; overflow:hidden; clip:rect(0, 0, 0, 0); white-space:nowrap; border:0; }
  .ma-glisse .ma-mot { white-space:nowrap; }
  .ma-glisse .ma-l { display:inline-block; animation:ma-monte .9s cubic-bezier(.2, .8, .3, 1) both; animation-delay:calc(var(--i) * 12ms); }
  .ma-glisse.descend .ma-l { animation-name:ma-descend; }
  @keyframes ma-monte { 0% { transform:translateY(.55em) scaleX(.7); color:#4F8BFF; letter-spacing:-.12em; } 60% { color:#4F8BFF; } 100% { transform:none; } }
  @keyframes ma-descend { 0% { transform:translateY(-.35em); } 40% { color:inherit; } 75% { transform:translateY(.35em) scaleX(1.25); color:#FF5A5A; letter-spacing:.14em; } 100% { transform:none; } }
  @media (prefers-reduced-motion: reduce) {
    .ma-svg, .ma-svg[data-humeur], .ma-z text, .ma-gamma .g-boule, .ma-doppler .d-avant, .ma-doppler .d-arriere, .ma-kepler .k-panneau, .ma-glisse .ma-l { animation:none; }
  }
"""

    const val CODE = """
// ------------------------------------------------------------------ the trio of mascots: Gamma, Kepler, Doppler (the site's mascottes.js, its drawings as they are)
const MN_HUMEURS = ['neutre', 'content', 'reflechit', 'surpris', 'rit', 'dort', 'clin', 'oups'];
/** Eyes at (x, y), half-size (rx, ry), apart by [ecart], in a mood. */
function mnYeux(x, y, ecart, rx, ry, humeur) {
  const g0 = x - ecart / 2, d = x + ecart / 2;
  const ouvert = (cx, s) => '<ellipse class="ma-oeil" cx="' + cx + '" cy="' + y + '" rx="' + (rx * (s || 1)) + '" ry="' + (ry * (s || 1)) + '"/>' +
    '<circle class="ma-reflet" cx="' + (cx + rx * 0.35) + '" cy="' + (y - ry * 0.4) + '" r="' + (rx * 0.34) + '"/>';
  const arc = cx => '<path class="ma-trait" d="M' + (cx - rx - 0.6) + ' ' + (y + 0.8) + 'q' + (rx + 0.6) + ' ' + (-ry * 1.5) + ' ' + (2 * rx + 1.2) + ' 0"/>';
  const ferme = cx => '<path class="ma-trait" d="M' + (cx - rx - 0.4) + ' ' + y + 'q' + (rx + 0.4) + ' ' + (ry * 0.9) + ' ' + (2 * rx + 0.8) + ' 0"/>';
  const enHaut = cx => '<ellipse class="ma-oeil" cx="' + cx + '" cy="' + y + '" rx="' + rx + '" ry="' + ry + '"/>' +
    '<circle class="ma-pupille" cx="' + (cx + rx * 0.3) + '" cy="' + (y - ry * 0.45) + '" r="' + (rx * 0.5) + '"/>';
  switch (humeur) {
    case 'rit': return arc(g0) + arc(d);
    case 'dort': return ferme(g0) + ferme(d);
    case 'clin': return ouvert(g0) + arc(d);
    case 'surpris': return ouvert(g0, 1.25) + ouvert(d, 1.25);
    case 'reflechit': return enHaut(g0) + enHaut(d);
    default: return ouvert(g0) + ouvert(d);
  }
}
/** The mouth at (x, y), [s] its size, in a mood (Gamma's own three curves when s = 1). */
function mnBouche(x, y, s, humeur) {
  const p = (dx, dy) => (x + dx * s) + ' ' + (y + dy * s);
  switch (humeur) {
    case 'content': return '<path class="ma-bouche" d="M' + p(-8, -2) + 'q' + 8 * s + ' ' + 9 * s + ' ' + 16 * s + ' 0"/>';
    case 'clin': return '<path class="ma-bouche" d="M' + p(-7, -1) + 'q' + 8 * s + ' ' + 7 * s + ' ' + 14 * s + ' -3"/>';
    case 'rit': return '<path class="ma-bouche-pleine" d="M' + p(-8, -2) + 'h' + 16 * s + 'q0 ' + 9 * s + ' ' + (-8 * s) + ' ' + 9 * s + 'q' + (-8 * s) + ' 0 ' + (-8 * s) + ' ' + (-9 * s) + 'z"/>';
    case 'surpris': return '<ellipse class="ma-bouche-pleine" cx="' + x + '" cy="' + (y + 1 * s) + '" rx="' + 3 * s + '" ry="' + 3.6 * s + '"/>';
    case 'reflechit': return '<path class="ma-bouche" d="M' + p(-5, 1) + 'q' + 5 * s + ' ' + (-1.5 * s) + ' ' + 10 * s + ' 1"/>';
    case 'dort': return '<ellipse class="ma-bouche-pleine" cx="' + (x + 1 * s) + '" cy="' + (y + 1 * s) + '" rx="' + 1.8 * s + '" ry="' + 1.4 * s + '"/>';
    case 'oups': return '<path class="ma-bouche" d="M' + p(-6, 2) + 'q' + 6 * s + ' ' + (-5 * s) + ' ' + 12 * s + ' 0"/>';
    default: return '<path class="ma-bouche" d="M' + p(-6, 0) + 'q' + 6 * s + ' ' + 4 * s + ' ' + 12 * s + ' 0"/>';
  }
}
/** What floats over a head: the Zs of sleep, a question, an exclamation, a laugh's sparks. */
function mnDessus(x, y, humeur) {
  switch (humeur) {
    case 'dort': return '<g class="ma-z"><text x="' + x + '" y="' + y + '">z</text><text x="' + (x + 5) + '" y="' + (y - 6) + '">z</text><text x="' + (x + 11) + '" y="' + (y - 13) + '">Z</text></g>';
    case 'reflechit': return '<text class="ma-signe" x="' + x + '" y="' + y + '">?</text>';
    case 'surpris': return '<text class="ma-signe" x="' + x + '" y="' + y + '">!</text>';
    case 'rit': return '<g class="ma-eclats"><path d="M' + x + ' ' + (y - 2) + 'l3 -4M' + (x + 6) + ' ' + y + 'l5 -2M' + (x - 5) + ' ' + (y - 1) + 'l-2 -4"/></g>';
    default: return '';
  }
}
const MN_DESSINS = {
  // Gamma: the VNA game's little blue robot; named after Γ, the reflection coefficient.
  gamma: h => '<path class="g-ant" d="M32 11V4"/><circle class="g-boule" cx="32" cy="4" r="3.4"/>' +
    '<rect class="g-corps" x="7" y="11" width="50" height="44" rx="17"/><rect class="g-visage" x="14" y="18" width="36" height="23" rx="9"/>' +
    mnYeux(32, 28, 14, 3.3, 4.2, h) + mnBouche(32, 35, 1, h) +
    '<circle class="g-joue" cx="18.5" cy="35" r="2.4"/><circle class="g-joue" cx="45.5" cy="35" r="2.4"/>' +
    '<text class="g-lettre" x="32" y="52.5" text-anchor="middle">Γ</text><path class="g-bras" d="M7 38c-5 2-6 7-4 10M57 38c5 2 6 7 4 10"/>' + mnDessus(50, 12, h),
  // Kepler: a small satellite, solar wings, round glasses; one antenna bent, the other… somewhere.
  kepler: h => '<g class="k-aile"><path class="k-mat" d="M13 33H10M51 33h3"/><rect class="k-panneau" x="0" y="24" width="10" height="18" rx="1.5"/>' +
    '<rect class="k-panneau" x="54" y="24" width="10" height="18" rx="1.5"/><path class="k-grille" d="M0 30h10M0 36h10M5 24v18M54 30h10M54 36h10M59 24v18"/></g>' +
    '<path class="k-antenne" d="M22 14L18 7l-5 -1"/><circle class="k-bout" cx="12.5" cy="6" r="2.2"/><path class="k-moignon" d="M42 14v-3"/>' +
    '<rect class="k-corps" x="13" y="13" width="38" height="39" rx="9"/><path class="k-feuille" d="M17 17.5q7.5 -3 15 0t15 0"/>' +
    '<rect class="k-visage" x="16.5" y="21" width="31" height="22" rx="8"/>' + mnYeux(32, 29.5, 12.4, 2.6, 3.3, h) +
    '<g class="k-lunettes"><circle cx="25.8" cy="29.5" r="4.9"/><circle cx="38.2" cy="29.5" r="4.9"/><path d="M30.7 29.5h2.6"/></g>' + mnBouche(32, 37.6, 0.72, h) +
    '<path class="k-pied" d="M24 52v4M40 52v4"/><text class="k-lettre" x="32" y="49.6" text-anchor="middle">a³/T²</text>' + mnDessus(47, 10, h),
  // Doppler: a round chap with a headset, its waves bunched up in front of it and spread out behind.
  doppler: h => '<g class="d-ondes"><path class="d-avant" d="M55 24q4 9 0 18M58.5 22q4.5 11 0 22M61.5 20q5 13 0 26"/>' +
    '<path class="d-arriere" d="M9 26q-3 7 0 14M4 22q-5 11 0 22"/></g>' +
    '<path class="d-meche" d="M24 14q2 -7 8 -8M30 13q3 -6 9 -5"/>' +
    '<circle class="d-corps" cx="32" cy="34" r="20"/><path class="d-casque" d="M13.5 31a18.5 18.5 0 0 1 37 0"/>' +
    '<rect class="d-ecouteur" x="9.5" y="27" width="7" height="12" rx="3.5"/><rect class="d-ecouteur" x="47.5" y="27" width="7" height="12" rx="3.5"/>' +
    '<path class="d-micro" d="M51 38q-2 8 -11 7"/><circle class="d-micro-b" cx="39" cy="45" r="1.8"/>' +
    mnYeux(32, 31, 13, 3.4, 4, h) + '<circle class="d-joue" cx="21" cy="38" r="2.4"/><circle class="d-joue" cx="43" cy="38" r="2.4"/>' + mnBouche(32, 39, 0.8, h) + mnDessus(48, 12, h),
};
/** The SVG of [qui] ('gamma', 'kepler', 'doppler') in [humeur]: decorative (the words carry the meaning). */
function mnDessin(qui, humeur) {
  const f = MN_DESSINS[qui] || MN_DESSINS.gamma;
  humeur = MN_HUMEURS.indexOf(humeur) >= 0 ? humeur : 'neutre';
  return '<svg class="ma-svg ma-' + qui + '" data-humeur="' + humeur + '" viewBox="-2 -4 68 66" aria-hidden="true" focusable="false">' + f(humeur) + '</svg>';
}
/** Doppler's words that slide: [html] split into letters gliding up ('monte') or down ('descend'); a hidden copy for the screen readers. */
function mnGlisse(html, sens) {
  if (!sens || (window.matchMedia && matchMedia('(prefers-reduced-motion: reduce)').matches)) return html;
  const t = document.createElement('div'); t.innerHTML = html;
  let i = 0;
  (function marche(n) {
    [...n.childNodes].forEach(c => {
      if (c.nodeType === 3) {
        const f = document.createDocumentFragment();
        c.textContent.split(/(\s+)/).forEach(w => {
          if (!w) return;
          if (/^\s+/.test(w)) { f.appendChild(document.createTextNode(' ')); return; }
          const m = document.createElement('span'); m.className = 'ma-mot';
          for (const ch of w) { const s = document.createElement('span'); s.className = 'ma-l'; s.style.setProperty('--i', String(i++)); s.textContent = ch; m.appendChild(s); }
          f.appendChild(m);
        });
        c.replaceWith(f);
      } else if (c.nodeType === 1) marche(c);
    });
  })(t);
  return '<span class="ma-sr">' + html + '</span><span class="ma-glisse ' + (sens === 'descend' ? 'descend' : 'monte') + '" aria-hidden="true">' + t.innerHTML + '</span>';
}
"""
}

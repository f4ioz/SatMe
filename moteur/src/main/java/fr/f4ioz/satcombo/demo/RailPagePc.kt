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
 * The rail by groups and the lighter header strip (SatMe-PC's page, the
 * journal's and the sheet's).
 *
 * The rail: each workspace is named (Ciel, Modes, Carnet, Station), shows the
 * tabs kept ([EPINGLES] at first, then the operator's stars) and folds the
 * others behind « +n ». « +n » or the group's name opens the group's menu:
 * every tab with its name and what it holds, a star to keep it in the rail.
 * The tab shown is always in the rail, kept or not. A rail icon hovered says
 * its name at once. The stars are this browser's (`rail-epingles`).
 *
 * The header: the two clocks one above the other; on a computer, when the
 * strip is full, what matters least leaves level by level (what the status
 * bar repeats, the station's line, then words whose icon stays) until no chip
 * is cut; on a phone, one row of chips above the radio line. The transmission
 * light and STOP are not touched.
 *
 * Everything hangs on `body.cadre-n`, put by [SCRIPT]: the phone's own pages
 * (`SATME_TELEPHONE`) keep the frame they had.
 */
object RailPagePc {
    /** The tabs the rail shows before the operator chooses: what a pass needs, the modes worked most, the station. */
    val EPINGLES = setOf("station", "agenda", "carte", "qo100", "datv", "sstv", "aprs", "ft8", "cw",
        "carnet", "images", "poste", "sdr", "son", "reglages")

    /** A workspace's « +n » row, after its tabs: the folded ones' number, the group's menu. */
    fun plus(nom: String): String =
        "<button type=\"button\" class=\"ws-p\" hidden aria-haspopup=\"true\" aria-expanded=\"false\" title=\"$nom : tous les onglets du groupe, et l'étoile pour en garder un ici\"><b>+</b><span>autres</span></button>"

    const val STYLE = """
  /* ---------------------------------------------------------------- the rail by groups (RailPagePc) */
  #onglets .ws-p { display:none; }
  @media (min-width:761px) {
    body.cadre-n #onglets .ws-l > [data-r]:not(.actif) { display:none; }
    /* A guided tour may point at any tab: all of them while it runs. */
    body.cadre-n:has(> #gd-voile) #onglets .ws-l > [data-r] { display:flex; }
    body.cadre-n #onglets .ws-t { display:flex; justify-content:center; height:17px; width:auto; margin:0 -3px; padding:0; font-size:11px; font-weight:600; letter-spacing:0; text-transform:none; color:var(--texte-3); }
    body.cadre-n #onglets .ws-t .ico { display:none; }
    body.cadre-n:not(.rail-ouvert) #onglets .ws-t span { display:block; overflow:visible; }
    body.cadre-n.rail-ouvert #onglets .ws-t { justify-content:flex-start; height:20px; margin:0; padding:0 10px; font-size:11px; font-weight:700; letter-spacing:1.1px; text-transform:uppercase; }
    body.cadre-n #onglets .ws-t:hover { background:transparent; color:var(--texte); }
    body.cadre-n #onglets .ws[data-ws="qo"] .ws-t, body.cadre-n #onglets .ws[data-ws="tv"] .ws-t { display:none; }
    body.cadre-n #onglets .ws-p { display:flex; justify-content:center; height:19px; padding:0; font-size:11px; font-weight:700; color:var(--texte-3); font-variant-numeric:tabular-nums; }
    body.cadre-n #onglets .ws-p[aria-expanded="true"] { background:var(--s3); color:var(--texte); }
    body.cadre-n.rail-ouvert #onglets .ws-p { justify-content:flex-start; gap:5px; padding:0 10px 0 13px; }
    body.cadre-n #onglets .ws-p span { font-weight:500; }
    body.cadre-n #onglets .ws.rm-ouvert .ws-t { color:var(--rx); }
  }
  /* A low window: the foot (theme, commands, shortcuts: all in the header too) leaves before a tab does. */
  @media (min-width:761px) and (max-height:840px) { body.cadre-n .rail-pied { display:none; } }
  .rail-menu { position:fixed; z-index:60; width:340px; max-width:calc(100vw - 70px); max-height:calc(100vh - 16px); overflow-y:auto; padding:8px; border-radius:var(--r3);
    background:var(--s2); border:1px solid var(--ligne-forte); box-shadow:var(--ombre-pop); color:var(--texte); font:var(--fs-m)/1.3 system-ui,-apple-system,'Segoe UI',Roboto,sans-serif; }
  .rail-menu[hidden], .rail-bulle[hidden] { display:none; }
  .rm-t { padding:2px 8px 6px; font-size:var(--fs-xs); font-weight:700; letter-spacing:1.1px; text-transform:uppercase; color:var(--texte-3); }
  .rm-i { display:flex; align-items:stretch; gap:2px; }
  .rail-menu button { border:none; border-radius:var(--r1); background:transparent; cursor:pointer; font:inherit; min-height:0; margin:0; }
  .rail-menu button:hover { background:var(--s3); }
  .rm-v { flex:1; min-width:0; display:grid; grid-template-columns:20px 1fr; column-gap:10px; align-items:center; text-align:left; padding:5px 8px; color:var(--texte); }
  .rm-v .ico { width:20px; height:20px; fill:currentColor; grid-row:1 / span 2; }
  .rm-v b { font-weight:600; }
  .rm-v small { grid-column:2; color:var(--texte-2); font-size:var(--fs-xs); }
  .rm-v.actif { color:var(--rx); background:color-mix(in srgb, var(--rx) 10%, transparent); }
  .rm-e { flex:none; width:34px; padding:0; color:var(--texte-3); font-size:16px; line-height:1; }
  .rm-e[aria-pressed="true"] { color:var(--sat); }
  .rm-p { margin:6px 8px 2px; color:var(--texte-3); font-size:var(--fs-xs); }
  .rm-p b { color:var(--sat); }
  .rail-bulle { position:fixed; z-index:61; pointer-events:none; max-width:270px; padding:5px 9px; border-radius:var(--r1); background:var(--s3); border:1px solid var(--ligne-forte);
    box-shadow:var(--ombre-pop); color:var(--texte); font:var(--fs-s)/1.35 system-ui,-apple-system,'Segoe UI',Roboto,sans-serif; }
  .rail-bulle b { display:block; font-weight:600; }
  .rail-bulle span { color:var(--texte-2); font-size:var(--fs-xs); }
  /* ---------------------------------------------------------------- the lighter header strip (RailPagePc) */
  /* The two clocks one above the other: the local time, the UTC below. */
  .h-heures { display:contents; }
  body.cadre-n .h-heures { display:inline-flex; flex-direction:column; align-items:flex-end; justify-content:center; flex:none; line-height:1.15; }
  body.cadre-n .h-heures #heure { padding-left:0; }
  body.cadre-n .h-heures .h-utc:empty { display:none; }
  /* A computer: when the strip is full, what matters least leaves first (serre-1 to serre-8, counted by the script):
     what the status bar repeats, the station's line, then words whose icon stays. Nothing is cut with « … » meanwhile,
     the sound chip and the satellite chip stay whole. The transmission light never gives way. « Écouter ici » keeps its
     words until the last level: a bare pair of headphones was not found as the button to hear the station. */
  @media (min-width:1101px) {
    body.cadre-n #tete.serre-1 > #cat-statut-court { display:none; }
    body.cadre-n #tete.serre-2 > #info-station { display:none; }
    body.cadre-n #tete.serre-3 .h-cmd kbd, body.cadre-n #tete.serre-3 #md-txt { display:none; }
    body.cadre-n #tete.serre-4 .h-cmd:not(#ec-btn) span, body.cadre-n #tete.serre-4 #h-ap-t { display:none; }
    body.cadre-n #tete.serre-5 .h-rien span { display:none; }
    body.cadre-n #tete.serre-6 #h-rx-m, body.cadre-n #tete.serre-6 #h-maj-t { display:none; }
    body.cadre-n #tete.serre-7 .h-txf span { display:none; }
    body.cadre-n #tete.serre-8 .h-utc, body.cadre-n #tete.serre-8 #ec-btn span { display:none; }
  }
  /* The name leaves the station's strip when it has no room for it (the window's title says it); the journal's and the sheet's keep it. */
  @media (min-width:1101px) and (max-width:1500px) { body.cadre-n #tete:has(> #hs-boite) > h1 { display:none; } }
  /* A phone: one row of chips above the radio line. What that line already says (satellite, pass, frequency) and what
     the Suivi tab and the settings hold (« Ne rien suivre », the interface) leave the strip. */
  @media (max-width:760px) {
    body.cadre-n header#tete { gap:4px 5px; }
    body.cadre-n #tete > h1, body.cadre-n #tete > #h-ui, body.cadre-n #tete > .h-rien { display:none; }
    body.cadre-n #tete:has(> #h-radio:not([hidden])) > #ctx-chip, body.cadre-n #tete:has(> #h-radio:not([hidden])) > #h-rx,
    body.cadre-n #tete:has(> #h-radio:not([hidden])) > #h-pass { display:none; }
    body.cadre-n #tete .h-puce { padding:3px 7px; }
    body.cadre-n #tete .h-txf span { display:none; }
  }
"""

    /**
     * The rail's groups, on every page that has the rail (it only reads the
     * rail's own markup and clicks its tabs: nothing of the page's script).
     */
    const val SCRIPT = """(function () {
  const nav = document.getElementById('onglets'); if (!nav || window.SATME_TELEPHONE) return;
  const corps = document.body, CLE = 'rail-epingles';
  corps.classList.add('cadre-n');
  // The phone's own page says who it is later in the page: the frame it had is given back.
  const pret = f => { if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', f); else f(); };
  pret(() => {
    if (window.SATME_TELEPHONE) corps.classList.remove('cadre-n');
    else {
      // The group's name opens its menu here; its key still goes to its last tab.
      nav.querySelectorAll('.ws-t').forEach(t => { if (t.title.indexOf(' — ') > 0) t.title = t.title.replace(' — ', ' : tous ses onglets — ') + ' : y aller'; });
      tete();
    }
  });
  const actifIci = () => corps.classList.contains('cadre-n') && !matchMedia('(max-width:760px)').matches;
  const idDe = e => e.dataset.v || (e.getAttribute('href') || '').replace('pc#', '');
  const onglets = w => [...w.querySelectorAll('.ws-l > *')];
  const dispo = e => !e.hidden && !e.classList.contains('mod-off') && !(document.documentElement.dataset.ui === 'simple' && e.classList.contains('ui-c'));
  const nomDe = e => { const s = e.querySelector('span'); return s ? s.textContent : idDe(e); };
  /** What a tab holds: its tooltip after the name (kept aside while the bubble shows). */
  const quoiDe = e => { const t = e.dataset.t || e.title || ''; const i = t.indexOf(' — '); return i < 0 ? '' : t.slice(i + 3); };
  // Kept or folded: what the page was served with, then what the operator starred or not.
  const defaut = {}; nav.querySelectorAll('.ws-l > *').forEach(e => { defaut[idDe(e)] = !e.hasAttribute('data-r'); });
  let choix = {};
  try { const j = JSON.parse(localStorage.getItem(CLE) || 'null'); if (j && typeof j === 'object') choix = j; } catch (x) {}
  const garde = id => (id in choix ? !!choix[id] : !!defaut[id]);
  let menu = null, ouvertSur = null, bulle = null;
  function applique() {
    nav.querySelectorAll('.ws').forEach(w => {
      const l = onglets(w), d = l.filter(dispo);
      l.forEach(e => { const r = !garde(idDe(e)); if (e.hasAttribute('data-r') !== r) e.toggleAttribute('data-r', r); });
      const p = w.querySelector('.ws-p'); if (!p) return;
      const n = d.filter(e => e.hasAttribute('data-r') && !e.classList.contains('actif')).length;
      // Nothing folded: no row (the group's name still opens its menu, to put a tab away).
      const cache = n === 0, t = '+' + n, mot = n === 1 ? 'autre' : 'autres';
      if (p.hidden !== cache) p.hidden = cache;
      const b = p.querySelector('b'), s = p.querySelector('span');
      if (b.textContent !== t) b.textContent = t;
      if (s.textContent !== mot) s.textContent = mot;
    });
  }
  function ferme() {
    if (!menu || menu.hidden) return;
    menu.hidden = true;
    if (ouvertSur) { ouvertSur.classList.remove('rm-ouvert'); const p = ouvertSur.querySelector('.ws-p'); if (p) p.setAttribute('aria-expanded', 'false'); }
    ouvertSur = null;
  }
  function ligne(e) {
    const id = idDe(e), i = document.createElement('div'); i.className = 'rm-i';
    const v = document.createElement('button'); v.type = 'button'; v.className = 'rm-v' + (e.classList.contains('actif') ? ' actif' : '');
    const ico = e.querySelector('svg, .ico-q'); if (ico) v.appendChild(ico.cloneNode(true)); else v.appendChild(document.createElement('i'));
    const b = document.createElement('b'); b.textContent = nomDe(e); v.appendChild(b);
    const q = quoiDe(e); if (q) { const s = document.createElement('small'); s.textContent = q; v.appendChild(s); }
    v.onclick = () => { ferme(); e.click(); };
    const k = document.createElement('button'); k.type = 'button'; k.className = 'rm-e';
    const peint = () => { const o = garde(id); k.textContent = o ? '★' : '☆'; k.setAttribute('aria-pressed', o ? 'true' : 'false');
      k.title = o ? 'Gardé dans le menu de gauche : clic pour le ranger ici' : 'Garder ' + nomDe(e) + ' dans le menu de gauche';
      k.setAttribute('aria-label', k.title); };
    k.onclick = () => { choix[id] = !garde(id); try { localStorage.setItem(CLE, JSON.stringify(choix)); } catch (x) {} applique(); peint(); };
    peint(); i.appendChild(v); i.appendChild(k); return i;
  }
  function ouvre(w) {
    if (ouvertSur === w) { ferme(); return; }
    ferme();
    if (!menu) { menu = document.createElement('div'); menu.id = 'rail-menu'; menu.className = 'rail-menu'; menu.setAttribute('role', 'dialog'); corps.appendChild(menu); }
    const nom = w.querySelector('.ws-t span').textContent;
    menu.textContent = ''; menu.setAttribute('aria-label', nom + ' : tous les onglets');
    const t = document.createElement('div'); t.className = 'rm-t'; t.textContent = nom; menu.appendChild(t);
    onglets(w).filter(dispo).forEach(e => menu.appendChild(ligne(e)));
    const p = document.createElement('div'); p.className = 'rm-p'; p.innerHTML = '<b>★</b> garde un onglet dans le menu de gauche, ☆ le range ici.'; menu.appendChild(p);
    menu.hidden = false; ouvertSur = w; w.classList.add('rm-ouvert');
    const wp = w.querySelector('.ws-p'); if (wp) wp.setAttribute('aria-expanded', 'true');
    const h = menu.offsetHeight;
    menu.style.left = Math.round(nav.getBoundingClientRect().right + 6) + 'px';
    menu.style.top = Math.max(8, Math.min(Math.round(w.getBoundingClientRect().top), innerHeight - h - 8)) + 'px';
  }
  // « +n » and the group's name: the group's menu (the page's own handler keeps the phone).
  nav.addEventListener('click', e => {
    if (!actifIci()) return;
    const t = e.target.closest('.ws-p, .ws-t'); if (!t || !nav.contains(t)) return;
    e.preventDefault(); e.stopPropagation(); cacheBulle(); ouvre(t.closest('.ws'));
  }, true);
  document.addEventListener('click', e => { if (menu && !menu.hidden && !e.target.closest('#rail-menu')) ferme(); });
  // Escape closes the menu too; it is never held back (the page's Escape stops a transmission).
  document.addEventListener('keydown', e => { if (e.key === 'Escape') ferme(); });
  window.addEventListener('resize', ferme);
  // A rail icon hovered: its name at once, what it holds below (the slow tooltip gives way meanwhile).
  function cacheBulle() {
    if (!bulle || bulle.hidden) return;
    bulle.hidden = true;
    nav.querySelectorAll('[data-t]').forEach(e => { e.title = e.dataset.t; delete e.dataset.t; });
  }
  nav.addEventListener('pointerover', e => {
    if (!actifIci() || e.pointerType !== 'mouse') return;
    const b = e.target.closest('.ws-l > *'); if (!b || b.dataset.t !== undefined) return;
    cacheBulle();
    if (!bulle) { bulle = document.createElement('div'); bulle.className = 'rail-bulle'; bulle.setAttribute('aria-hidden', 'true'); corps.appendChild(bulle); }
    if (b.title) { b.dataset.t = b.title; b.removeAttribute('title'); }
    bulle.textContent = '';
    const n = document.createElement('b'); n.textContent = nomDe(b); bulle.appendChild(n);
    const q = quoiDe(b); if (q) { const s = document.createElement('span'); s.textContent = q; bulle.appendChild(s); }
    bulle.hidden = false;
    const r = b.getBoundingClientRect();
    bulle.style.left = Math.round(nav.getBoundingClientRect().right + 6) + 'px';
    bulle.style.top = Math.max(4, Math.min(Math.round(r.top + r.height / 2 - bulle.offsetHeight / 2), innerHeight - bulle.offsetHeight - 4)) + 'px';
  });
  nav.addEventListener('pointerout', e => { const b = e.target.closest('.ws-l > *'); if (b && !b.contains(e.relatedTarget)) cacheBulle(); });
  nav.addEventListener('pointerdown', cacheBulle);
  // The tabs offered, the modules, the interface (simple, complete), the tab shown: the counts follow.
  let attente = 0;
  const plusTard = () => { if (!attente) attente = setTimeout(() => { attente = 0; applique(); }, 30); };
  new MutationObserver(plusTard).observe(nav, { subtree: true, attributes: true, attributeFilter: ['hidden', 'class'] });
  new MutationObserver(plusTard).observe(document.documentElement, { attributes: true, attributeFilter: ['data-ui'] });
  applique();
  // The header strip, on a computer: while a chip is cut (the sound's, the satellite's…), one more level leaves.
  function tete() {
    const t = document.getElementById('tete'), proteges = ['h-son', 'ctx-chip', 'info-station', 'cat-statut-court', 'h-ap'].map(i => document.getElementById(i)).filter(e => e);
    if (!t || !document.getElementById('h-son')) return;
    const NIV = 8; let niveau = 0, vu = '', demande = 0;
    const pose = n => { niveau = n; for (let i = 1; i <= NIV; i++) t.classList.toggle('serre-' + i, i <= n); };
    const plein = () => t.scrollWidth > t.clientWidth + 1 || proteges.some(e => e.clientWidth > 0 && e.scrollWidth > e.clientWidth + 1);
    const empreinte = () => t.clientWidth + '|' + [...t.children].map(e => e.hidden ? '' : e.textContent.length).join(',');
    function ajuste() {
      demande = 0;
      const large = corps.classList.contains('cadre-n') && matchMedia('(min-width:1101px)').matches;
      if (!large) { if (niveau) pose(0); vu = ''; return; }
      // Nothing changed and nothing cut: kept. Else counted again from nothing hidden.
      if (empreinte() === vu && !plein()) return;
      let n = 0; pose(0);
      while (n < NIV && plein()) pose(++n);
      vu = empreinte();
    }
    const plusTard = () => { if (!demande) demande = requestAnimationFrame(ajuste); };
    // The clocks tick every second and never change width: they do not ask for a new count.
    const compte = m => { const e = m.target.nodeType === 1 ? m.target : m.target.parentNode; return !e || !e.closest('.h-heures'); };
    new MutationObserver(l => { if (l.some(compte)) plusTard(); })
      .observe(t, { subtree: true, childList: true, characterData: true, attributes: true, attributeFilter: ['hidden', 'style'] });
    window.addEventListener('resize', plusTard);
    ajuste();
  }
})();"""
}

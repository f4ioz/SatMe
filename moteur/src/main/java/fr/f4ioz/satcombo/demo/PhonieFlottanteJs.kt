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
 * QO-100 tab: « Phonie → texte » in a floating window over the page. The
 * transcript of the frequency listened to, newest at the top, each line
 * with its time, frequency and the flag of the language heard (a neutral
 * flag and « ? » when the language is not sure).
 *
 * Moved by its title bar (mouse and touch), reduced, closed and opened again
 * from the cockpit's button; its place and size kept in localStorage (in
 * try/catch) and brought back inside the screen when the browser shrinks.
 * It reads what « Phonie → texte » already polls (PH, phListe): it asks
 * nothing of its own, and turns nothing on but the transcript, on a click.
 *
 * [phfBorne], [phfLit], [phfDrapeau] and [phfLignes] are pure (tested under
 * node). Plain constants: no Kotlin template, no JS template literal.
 */
object PhonieFlottanteJs {

    const val CSS = """
  /* ---------------------------------------------------------------- QO-100 : fenêtre flottante Phonie → texte (PhonieFlottanteJs) */
  .phf { position:fixed; z-index:60; display:flex; flex-direction:column; min-width:220px; min-height:36px; resize:both; overflow:hidden;
    background:color-mix(in srgb, var(--s1) var(--phf-op, 100%), transparent); color:var(--texte); border:1px solid var(--ligne-forte); border-radius:var(--r3, 10px); box-shadow:0 10px 32px rgba(0,0,0,.35); }
  .phf[hidden] { display:none; }
  .phf.reduite { resize:none; height:auto !important; }
  .phf.reduite .phf-corps { display:none; }
  .phf-barre { display:flex; align-items:center; gap:6px; padding:5px 6px 5px 10px; cursor:move; touch-action:none; user-select:none;
    flex-wrap:wrap; background:color-mix(in srgb, var(--s2, rgba(127,127,127,.12)) var(--phf-op, 100%), transparent); border-bottom:1px solid var(--ligne-forte); font-weight:700; }
  .phf-barre #phf-titre { margin-right:auto; }
  .phf-sous { flex:1 0 100%; display:flex; align-items:center; gap:6px; font-weight:400; font-size:var(--fs-s, 12px); min-width:0; }
  .phf-sous .phf-f { flex:1; min-width:0; opacity:.85; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .phf-sous .phf-f.alerte { opacity:1; color:var(--ambre, #d08a00); font-weight:700; white-space:normal; }
  .phf-sous button { font-size:var(--fs-s, 12px); padding:1px 6px; min-width:0; white-space:nowrap; }
  .phf.reduite .phf-sous, .phf.reduite .phf-reg { display:none; }
  .phf-reg { display:flex; flex-direction:column; gap:5px; padding:6px 10px; font-size:var(--fs-s, 12px); border-bottom:1px solid var(--ligne-forte);
    background:color-mix(in srgb, var(--s2, rgba(127,127,127,.12)) var(--phf-op, 100%), transparent); }
  .phf-reg[hidden] { display:none; }
  .phf-reg label { display:flex; align-items:center; gap:8px; }
  .phf-reg label > span:first-child { min-width:92px; }
  .phf-reg input[type=range] { flex:1; min-width:0; }
  .phf-reg b { min-width:42px; text-align:right; font-weight:600; }
  .phf-pal { display:flex; flex-wrap:wrap; align-items:center; gap:5px; }
  .phf-pal .phf-p { width:20px; height:20px; padding:0; min-width:0; border-radius:50%; border:2px solid var(--ligne-forte); cursor:pointer; }
  .phf-pal .phf-p[aria-pressed=true] { border-color:var(--texte); box-shadow:0 0 0 2px var(--accent, #4aa3ff); }
  .phf-pal .phf-p.auto { width:auto; padding:0 8px; border-radius:10px; font-size:11px; background:var(--s2, transparent); color:var(--texte); }
  .phf-pal input[type=color] { width:26px; height:22px; padding:0; border:none; background:none; }
  .phf-barre button { padding:1px 8px; min-width:28px; cursor:pointer; }
  .phf-corps { flex:1; min-height:0; display:flex; flex-direction:column; }
  .phf-msg { padding:10px; font-size:var(--fs-s, 13px); }
  .phf-msg button { margin-left:8px; }
  .phf-fil { flex:1; min-height:0; overflow-y:auto; padding:6px 8px; font-size:var(--phf-fs, 14px); color:var(--phf-c, var(--texte)); text-shadow:var(--phf-ombre, none); }
  .phf-fil .phf-tr { color:color-mix(in srgb, var(--phf-c, var(--texte)) 80%, transparent); }
  .phf-l { padding:3px 0 3px 7px; margin:3px 0; border-left:3px solid var(--vert); line-height:1.35; }
  .phf-l.moyen { border-left-color:var(--ambre); }
  .phf-l.douteux { border-left-color:var(--rose); opacity:.8; }
  .phf-l .phf-tr { font-size:.85em; opacity:.9; font-style:italic; }
  .phf-l .phf-suite { opacity:.6; }
  .phf-l .phf-m { font-size:.85em; opacity:.75; margin-right:6px; white-space:nowrap; }
  .phf-l .phf-d { font-family:Drapeaux,system-ui; margin-right:4px; }
  .phf-l .phf-q { font-weight:800; color:var(--ambre, #d08a00); margin-right:4px; }
  .phf-l.provisoire { opacity:.6; font-style:italic; }
  .phf-vide { padding:10px; opacity:.75; font-size:var(--fs-s, 13px); }
"""

    const val HTML = """<div id="phf" class="phf" hidden role="dialog" aria-labelledby="phf-titre">
  <div class="phf-barre" id="phf-barre" title="Glisser pour déplacer · coin bas-droit pour la taille"><span id="phf-titre">🗨 Phonie → texte</span><button id="phf-regb" onclick="phfRegOuvre()" title="Réglages : transparence, taille et couleur du texte" aria-label="Réglages" aria-expanded="false">⚙</button>
    <button id="phf-reduit" onclick="phfReduit()" title="Réduire" aria-label="Réduire">▁</button><button onclick="phfFerme()" title="Fermer (le bouton « Phonie » du cockpit la rouvre)" aria-label="Fermer">✕</button>
    <div class="phf-sous"><span class="phf-f" id="phf-f"></span><button id="phf-suit" hidden onclick="phfSuit()" title="Place le canal « Phonie » de Décodeurs multiples sur la fréquence que tu écoutes (réception seule)">Suivre mon écoute</button><button id="phf-retire" hidden onclick="phfRetireCanal()" title="Retire le canal « Phonie » : la transcription suit alors la descente écoutée">Retirer le canal</button></div></div>
  <div class="phf-reg" id="phf-reg" hidden>
    <label><span>Transparence</span><input type="range" id="phf-r-fond" min="0" max="80" step="1" oninput="phfRegSaisie()"><b id="phf-v-fond"></b></label>
    <label><span>Taille du texte</span><input type="range" id="phf-r-taille" min="12" max="40" step="1" oninput="phfRegSaisie()"><b id="phf-v-taille"></b></label>
    <div class="phf-pal" id="phf-pal"><span style="min-width:92px">Couleur du texte</span></div>
    <label><span>Texte en direct</span><select id="phf-r-direct" onchange="phRegle('direct=' + this.value)" title="Rapide : le texte en cours s’écrit pendant que l’on parle, remplacé par le définitif à la pause (plus de calcul). Économe : une phrase s’écrit à la pause."><option value="1">rapide</option><option value="0">économe</option></select></label>
  </div>
  <div class="phf-corps"><div id="phf-msg" class="phf-msg" hidden></div><div id="phf-fil" class="phf-fil" aria-live="polite"></div></div>
</div>
"""

    const val CODE = """
// ---- QO-100: « Phonie → texte » floating over the page (PhonieFlottanteJs)
var PH_DRAPEAU = { fr: 'FR', en: 'GB', de: 'DE', es: 'ES', it: 'IT', pl: 'PL', pt: 'PT', nl: 'NL', cs: 'CZ', sk: 'SK', ru: 'RU', uk: 'UA', ja: 'JP', hu: 'HU', ro: 'RO', el: 'GR', sv: 'SE', fi: 'FI', da: 'DK', no: 'NO', hr: 'HR', sl: 'SI', tr: 'TR', zh: 'CN', ca: 'ES' };
var PHF_CLE = 'tq-phf', PHF_MARGE = 4, PHF_MIN_L = 240, PHF_MIN_H = 120, PHF_BARRE = 34, PHF_PROBA = 0.6, PHF_ECART = 3000;
/** The window kept inside a vw × vh screen: never wider or taller than it, never out of it (reduced: its bar only). Pure. */
function phfBorne(p, vw, vh) {
  var m = PHF_MARGE, n = function (v, d) { v = +v; return isFinite(v) ? v : d; };
  var w = Math.min(Math.max(n(p.w, 380), PHF_MIN_L), Math.max(1, vw - 2 * m));
  var h = Math.min(Math.max(n(p.h, 240), PHF_MIN_H), Math.max(1, vh - 2 * m));
  var hv = p.reduite ? Math.min(PHF_BARRE, h) : h;
  var x = Math.max(m, Math.min(n(p.x, vw - w - m), vw - w - m));
  var y = Math.max(m, Math.min(n(p.y, vh - hv - m), vh - hv - m));
  return { x: Math.round(x), y: Math.round(y), w: Math.round(w), h: Math.round(h), reduite: !!p.reduite, fermee: !!p.fermee };
}
/** Where it opens the first time: bottom right, 380 × 240. */
function phfDefaut(vw, vh) { return phfBorne({ x: vw - 380 - 16, y: vh - 240 - 16, w: 380, h: 240 }, vw, vh); }
/** What localStorage kept (any text, even broken), made safe for this screen. Pure. */
function phfLit(texte, vw, vh) {
  var o = null;
  try { o = JSON.parse(texte || 'null'); } catch (x) { o = null; }
  if (!o || typeof o !== 'object' || !isFinite(+o.x) || !isFinite(+o.y)) return phfDefaut(vw, vh);
  return phfBorne(o, vw, vh);
}
/** The flag for a language heard: its country when the engine is sure enough, else none (neutral flag, « ? »). Pure. */
function phfDrapeau(langue, proba) {
  var l = String(langue || '').replace(/^~/, '').toLowerCase().slice(0, 2), c = PH_DRAPEAU[l] || '';
  var sur = !!c && +proba >= PHF_PROBA;
  return { code: sur ? c : '', sur: sur, langue: l };
}
/** The overs of the frequency listened to ([hz]; those without a frequency kept), oldest first, [max] at most. Pure. */
function phfLignes(bulles, hz, max) {
  var l = (bulles || []).filter(function (b) { return b && (b.freq == null || !hz || Math.abs(b.freq - hz) <= PHF_ECART); });
  return l.slice(Math.max(0, l.length - (max || 60)));
}
// The look: transparency (0 to 80 %), size of the text (12 to 40 px), its colour — the Journal's palette for the subtitles (white, yellow, …).
var PHF_REG_CLE = 'tq-phf-reg', PHF_FOND = [0, 80], PHF_TAILLE = [12, 40], PHF_ECART_ALERTE = 3000;
var PHF_COULEURS = ['#FFFFFF', '#FFD166', '#7CFC9A', '#6EC6FF', '#FF9F7A', '#FF8FD0', '#C9A7FF', '#000000'];
function phfPince(v, mn, mx, d) { v = Math.round(+v); return isFinite(v) ? Math.max(mn, Math.min(mx, v)) : d; }
/** The look made safe: both sliders inside their bounds, the colour « auto » (follows the theme) or a #RRGGBB. Pure. */
function phfRegBorne(r) {
  r = r && typeof r === 'object' ? r : {};
  var c = /^#[0-9a-fA-F]{6}$/.test(String(r.coul || '')) ? String(r.coul).toUpperCase() : 'auto';
  return { fond: phfPince(r.fond, PHF_FOND[0], PHF_FOND[1], 0), taille: phfPince(r.taille, PHF_TAILLE[0], PHF_TAILLE[1], 14), coul: c };
}
/** What localStorage kept (any text, even broken), made safe. Pure. */
function phfRegLit(texte) {
  var o = null;
  try { o = JSON.parse(texte || 'null'); } catch (x) { o = null; }
  return phfRegBorne(o);
}
/** The CSS values for a look: the window's opacity, the text size, its colour (empty: the theme's), the shadow keeping it readable once transparent. Pure. */
function phfRegStyle(r) {
  r = phfRegBorne(r);
  return { op: (100 - r.fond) + '%', fs: r.taille + 'px', couleur: r.coul === 'auto' ? '' : r.coul,
    ombre: r.fond > 0 ? '0 0 3px rgba(0,0,0,.95), 0 1px 2px rgba(0,0,0,.9)' : '' };
}
/** 10489733000 Hz → « 10 489,733 » (MHz, thousands spaced). Pure. */
function phfMHz(hz) {
  var t = (hz / 1e6).toFixed(3).split('.'), e = t[0].replace(/\B(?=(\d{3})+$)/g, ' ');
  return e + ',' + t[1];
}
/** The frequency transcribed against the one listened to: [alerte] when they are more than 3 kHz apart (another station is read). Pure. */
function phfEcart(canalHz, ecouteHz) {
  var c = +canalHz, e = +ecouteHz;
  if (!isFinite(c) || c <= 0) return { alerte: false, canal: false, ecart: 0, texte: isFinite(e) && e > 0 ? phfMHz(e) + ' MHz' : '' };
  if (!isFinite(e) || e <= 0) return { alerte: false, canal: true, ecart: 0, texte: phfMHz(c) + ' MHz' };
  var d = Math.abs(c - e);
  return d > PHF_ECART_ALERTE
    ? { alerte: true, canal: true, ecart: d, texte: '⚠ transcrit ' + phfMHz(c) + ', tu écoutes ' + phfMHz(e) }
    : { alerte: false, canal: true, ecart: d, texte: phfMHz(c) + ' MHz' };
}
var PHF = null, phfVu = '', PHFR = null;
function phfEtat() {
  if (PHF) return PHF;
  var t = null; try { t = localStorage.getItem(PHF_CLE); } catch (x) {}
  PHF = phfLit(t, window.innerWidth, window.innerHeight);
  return PHF;
}
function phfGarde() { try { localStorage.setItem(PHF_CLE, JSON.stringify(PHF)); } catch (x) {} }
function phfPose() {
  phfRegApplique();
  var e = g('phf'), p = PHF = phfBorne(phfEtat(), window.innerWidth, window.innerHeight);
  e.style.left = p.x + 'px'; e.style.top = p.y + 'px'; e.style.width = p.w + 'px';
  if (!p.reduite) e.style.height = p.h + 'px';
  e.classList.toggle('reduite', p.reduite);
  txt('phf-reduit', p.reduite ? '▢' : '▁'); g('phf-reduit').title = p.reduite ? 'Agrandir' : 'Réduire';
}
function phfOuvre() { phfEtat().fermee = false; PHF.reduite = false; phfGarde(); phfTic(); }
function phfFerme() { phfEtat().fermee = true; phfGarde(); phfTic(); }
function phfReduit() { phfEtat().reduite = !PHF.reduite; phfPose(); phfGarde(); }
/** The frequency the transcript listens to: the voice channel of « Décodeurs multiples » when there is one, else the receiver's. */
function phfCanal() { return (typeof MU !== 'undefined' && MU && MU.option && MU.canaux) ? MU.canaux.find(function (c) { return c.decodeur === 'phonie'; }) || null : null; }
function phfEcoute() { return typeof O !== 'undefined' && O ? O.descente : 0; }
function phfHz() { var k = phfCanal(); return k ? k.hz : phfEcoute(); }
/** The voice channel moved onto the frequency listened to (reception only), or taken off. */
async function phfSuit() { var k = phfCanal(); if (k && phfEcoute() > 0) await muPost('regle?id=' + k.id + '&hz=' + Math.round(phfEcoute())); phfTic(); }
async function phfRetireCanal() { var k = phfCanal(); if (k) await muPost('retire?id=' + k.id); phfTic(); }
// ---- the look: kept, applied at once
function phfRegEtat() {
  if (PHFR) return PHFR;
  var t = null; try { t = localStorage.getItem(PHF_REG_CLE); } catch (x) {}
  return PHFR = phfRegLit(t);
}
function phfRegGarde() { try { localStorage.setItem(PHF_REG_CLE, JSON.stringify(PHFR)); } catch (x) {} }
function phfRegApplique() {
  var r = phfRegEtat(), st = phfRegStyle(r), e = g('phf');
  e.style.setProperty('--phf-op', st.op); e.style.setProperty('--phf-fs', st.fs);
  if (st.couleur) e.style.setProperty('--phf-c', st.couleur); else e.style.removeProperty('--phf-c');
  e.style.setProperty('--phf-ombre', st.ombre || 'none');
  txt('phf-v-fond', r.fond + ' %'); txt('phf-v-taille', r.taille + ' px');
  var pal = g('phf-pal').querySelectorAll('.phf-p');
  for (var i = 0; i < pal.length; i++) pal[i].setAttribute('aria-pressed', String((pal[i].dataset.c || 'auto') === r.coul));
  var cc = g('phf-r-coul'); if (cc && r.coul !== 'auto') cc.value = r.coul.toLowerCase();
}
function phfRegSaisie() {
  PHFR = phfRegBorne({ fond: g('phf-r-fond').value, taille: g('phf-r-taille').value, coul: phfRegEtat().coul });
  phfRegApplique(); phfRegGarde();
}
function phfRegCoul(c) { PHFR = phfRegBorne({ fond: phfRegEtat().fond, taille: phfRegEtat().taille, coul: c }); phfRegApplique(); phfRegGarde(); }
function phfRegOuvre() {
  var p = g('phf-reg'), r = phfRegEtat();
  p.hidden = !p.hidden; g('phf-regb').setAttribute('aria-expanded', String(!p.hidden));
  g('phf-r-fond').value = r.fond; g('phf-r-taille').value = r.taille; phfRegApplique();
}
(function () {
  var pal = g('phf-pal'), b = document.createElement('button');
  b.className = 'phf-p auto'; b.textContent = 'auto'; b.title = 'Automatique : suit le thème'; b.onclick = function () { phfRegCoul('auto'); }; pal.appendChild(b);
  PHF_COULEURS.forEach(function (c) {
    var x = document.createElement('button'); x.className = 'phf-p'; x.dataset.c = c; x.style.background = c; x.title = c; x.setAttribute('aria-label', 'Couleur ' + c);
    x.onclick = function () { phfRegCoul(c); }; pal.appendChild(x);
  });
  var i = document.createElement('input'); i.type = 'color'; i.id = 'phf-r-coul'; i.value = '#ffffff'; i.title = 'Une autre couleur';
  i.oninput = function () { phfRegCoul(i.value); }; pal.appendChild(i);
})();
function phfLigne(b) {
  var d = phfDrapeau(b.langue, b.proba), f = b.freq ? (b.freq / 1e6).toFixed(4).replace('.', ',') : '';
  var dr = d.sur ? '<span class="phf-d" title="Langue parlée : ' + esc(d.langue) + '">' + f8Drapeau(d.code) + '</span>'
    : '<span class="phf-d" title="Langue incertaine' + (d.langue ? ' (' + esc(d.langue) + ' ?)' : '') + '">🏳</span><span class="phf-q">?</span>';
  // As the « Phonie → texte » card and TellusMe's bubbles: the callsigns lit (⚠ to check), the confidence as the edge's colour, « … » while said.
  var c = Math.max(0, Math.min(1, b.conf == null ? 1 : b.conf)), ton = c > 0.7 ? 'sur' : c > 0.5 ? 'moyen' : 'douteux';
  var tr = b.traduction && b.traduction !== b.texte ? '<div class="phf-tr">' + esc(b.traduction) + '</div>' : '';
  return '<div class="phf-l ' + ton + (b.provisoire ? ' provisoire' : '') + '"><span class="phf-m">' + hm(b.t, true) + (f ? ' · ' + f : '') + '</span>' + dr +
    (b.elements ? phTexte(b) : esc(b.texte || '')) + (b.provisoire ? '<span class="phf-suite">…</span>' : '') + tr + '</div>';
}
function phfTic() {
  var e = g('phf'), p = phfEtat(), voir = !g('v-qo100').hidden && !p.fermee;
  if (g('tq-phf-b')) g('tq-phf-b').setAttribute('aria-pressed', String(voir));
  if (e.hidden === voir) { e.hidden = !voir; if (voir) phfPose(); }
  if (!voir) return;
  var j = typeof PH !== 'undefined' ? PH : null, m = '', bouton = '';
  if (!j) m = 'La transcription de la phonie n’est pas disponible sur ce poste.';
  else if (!j.on && !j.installe) m = 'La transcription n’est pas installée : Réglages › Phonie → texte.';
  else if (!j.on) { m = 'La transcription est éteinte : rien de ce qui est dit n’est écrit.'; bouton = '<button class="primaire" onclick="phRegle(\'on=1\')">Activer</button>'; }
  var hm2 = m ? esc(m) + bouton : '';
  if (g('phf-msg').dataset.vu !== hm2) { g('phf-msg').dataset.vu = hm2; g('phf-msg').innerHTML = hm2; }
  g('phf-msg').hidden = !m;
  var hz = phfHz(), k = phfCanal(), ec = phfEcart(k ? k.hz : 0, phfEcoute());
  txt('phf-f', ec.canal || phfEcoute() > 0 ? ec.texte : '');
  g('phf-f').classList.toggle('alerte', ec.alerte);
  g('phf-suit').hidden = !(k && ec.alerte); g('phf-retire').hidden = !(k && ec.alerte);
  if (j && g('phf-r-direct') && document.activeElement !== g('phf-r-direct')) g('phf-r-direct').value = j.direct ? '1' : '0';
  var l = phfLignes((typeof phListe !== 'undefined' ? phListe : []).concat(j && j.provisoires ? j.provisoires : []), hz, 60);
  // Newest on top (asked 07/12): what was just said is seen without scrolling.
  var h = l.slice().reverse().map(phfLigne).join('') || (j && j.on ? '<div class="phf-vide">À l’écoute : la voix de cette fréquence s’écrira ici.</div>' : '');
  if (h === phfVu) return;
  // Kept at the top while it is there; left where the reader scrolled down to read older lines.
  var f = g('phf-fil'), haut = f.scrollTop <= 8;
  phfVu = h; f.innerHTML = h;
  if (haut) f.scrollTop = 0;
}
(function () {
  var b = g('phf-barre'), e = g('phf'), d = null;
  b.addEventListener('pointerdown', function (ev) {
    if (ev.target.closest('button')) return;
    d = { x: ev.clientX, y: ev.clientY, p: Object.assign({}, phfEtat()) };
    b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  b.addEventListener('pointermove', function (ev) {
    if (!d) return;
    PHF = phfBorne(Object.assign({}, d.p, { x: d.p.x + ev.clientX - d.x, y: d.p.y + ev.clientY - d.y }), window.innerWidth, window.innerHeight);
    e.style.left = PHF.x + 'px'; e.style.top = PHF.y + 'px';
  });
  var fin = function () { if (d) { d = null; phfGarde(); } };
  b.addEventListener('pointerup', fin); b.addEventListener('pointercancel', fin);
  // The size, from the corner: kept, inside the screen.
  if (window.ResizeObserver) new ResizeObserver(function () {
    if (e.hidden || !PHF || PHF.reduite) return;
    var w = e.offsetWidth, h = e.offsetHeight;
    if (Math.abs(w - PHF.w) < 2 && Math.abs(h - PHF.h) < 2) return;
    PHF.w = w; PHF.h = h; phfPose(); phfGarde();
  }).observe(e);
  window.addEventListener('resize', function () { if (!e.hidden) phfPose(); });
  setInterval(phfTic, 1000);
})();
"""
}

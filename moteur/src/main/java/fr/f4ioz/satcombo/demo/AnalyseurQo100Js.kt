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
 * The QO-100 cockpit's analyser: a fine spectrum over the narrow-band
 * transponder's waterfall. The lines come as one byte a column over a
 * WebSocket (`api/qo100/analyseur/ws`, the server's FFT of 8k to 64k points
 * as the zoom asks); without it (the phone) the panorama's JSON lines feed it.
 *
 * The spectrum: averaged (exponential), peaks held and falling slowly, the
 * noise floor drawn, a dB grid, a smoothed curve filled with a gradient, the
 * band plan, the beacons and their offset, the passband, the frequency axis
 * in MHz (downlink) with ticks following the zoom. The waterfall: perceptual
 * palettes, contrast and brightness set from the noise floor (two sliders
 * beside), its speed; each new line shifts the picture by a copy, nothing
 * else is drawn again. Full screen on a button.
 *
 * A click tunes the receiver only (the existing route, the sideband taken
 * into account by the server). Nothing here transmits.
 *
 * « Zones en réception » (on by default, kept with the settings): what
 * receives now (`api/qo100/zones`, read each second) drawn on both as
 * translucent bands in its decoder's colour, outlined, each with a short label:
 * the main SSTV decoder (a stronger edge), « QO-100 en parallèle », the SSTV
 * channels, « Décodeurs multiples », the CW skimmer. A picture under way makes
 * its band breathe. The SSTV search's zone is a discreet line at the top of
 * the spectrum, its last find a mark with the mode for two minutes. Hovering a
 * band tells its decoder, dial, mode, progress and live mark; a click on an
 * SSTV channel's band does as « Écouter ce canal » (receive only).
 */
object AnalyseurQo100Js {

    /** The settings' button, in the waterfall card's title. */
    const val BOUTONS = """<button class="sp-b" id="qa-b-reg" onclick="qaReglages()" aria-expanded="false" title="Analyseur : palette, contraste et luminosité automatiques, vitesse, moyenne, crêtes">◫<span>Analyseur</span></button><button class="sp-b" id="qa-b-plein" onclick="qaPleinEcran()" title="Analyseur en plein écran (Échap pour revenir)">⛶<span>Plein écran</span></button>"""

    /** The spectrum over the waterfall and the settings, at the start of the analyser's zone. */
    const val TETE = """<div id="qa-zone" class="qa-zone">
          <div class="qa-dans"><button type="button" class="sp-b" onclick="qaReglages()" title="Réglages de l'analyseur">◫</button><button type="button" class="sp-b" onclick="qaPleinEcran()" title="Quitter le plein écran (Échap)">✕</button></div>
          <canvas id="o-spectre" class="qa-spectre" aria-label="Spectre du transpondeur : moyenne, crêtes, plancher de bruit ; un clic y accorde le récepteur ; molette : zoom, glisser : déplacer, double-clic : vue entière"></canvas>
          <dialog id="qa-reg" class="qa-reg" aria-label="Réglages de l'analyseur">
            <div class="ligne" style="margin:0 0 6px"><b>Analyseur</b><span class="petit" id="qa-info" style="margin-left:auto"></span><button type="button" style="padding:2px 8px" onclick="qaReglages(false)" aria-label="Fermer">✕</button></div>
            <label class="qa-l">Palette <select id="qa-pal" onchange="qaRegle('pal', this.value)"><option value="turbo">Turbo</option><option value="viridis">Viridis</option><option value="classique">Classique SDR</option><option value="gris">Gris</option></select></label>
            <label class="qa-l" title="Le bas de l'échelle suit le plancher de bruit mesuré"><input type="checkbox" id="qa-auto" onchange="qaRegle('auto', this.checked)"> Contraste et luminosité automatiques</label>
            <label class="qa-l">Contraste <input type="range" id="qa-contraste" min="15" max="90" step="1" oninput="qaRegle('contraste', +this.value)"><span class="petit" id="qa-contraste-v"></span></label>
            <label class="qa-l">Luminosité <input type="range" id="qa-lum" min="-20" max="20" step="1" oninput="qaRegle('lum', +this.value)"><span class="petit" id="qa-lum-v"></span></label>
            <label class="qa-l">Vitesse <input type="range" id="qa-vitesse" min="1" max="25" step="1" oninput="qaRegle('vitesse', +this.value)"><span class="petit" id="qa-vitesse-v"></span></label>
            <label class="qa-l">Moyenne <input type="range" id="qa-moy" min="0" max="0.95" step="0.05" oninput="qaRegle('moy', +this.value)"><span class="petit" id="qa-moy-v"></span></label>
            <label class="qa-l"><input type="checkbox" id="qa-crete" onchange="qaRegle('crete', this.checked)"> Maintien des crêtes (retombe lentement)</label>
            <label class="qa-l" title="Ce qui reçoit en ce moment, en bandes translucides aux couleurs des décodeurs : SSTV principal, QO-100 en parallèle, canaux SSTV, décodeurs multiples, skimmer CW ; la zone fouillée par la recherche SSTV et sa dernière trouvaille. Au survol, le détail ; un clic sur un canal SSTV l’écoute. Réception seule."><input type="checkbox" id="qa-zones" onchange="qaRegle('zones', this.checked)"> Zones en réception</label>
          </dialog>
"""

    /** The end of the analyser's zone, after the waterfall and its bubble. */
    const val FIN = """</div>
"""

    const val STYLE = """
  .qa-zone { position:relative; display:flex; flex-direction:column; }
  .qa-spectre { width:100%; height:130px; display:block; margin-top:6px; cursor:crosshair; touch-action:pan-y; }
  .qa-zone .tq-pano { margin-top:0; }
  .qa-reg { position:absolute; right:6px; top:8px; left:auto; z-index:8; margin:0; width:300px; max-width:calc(100% - 12px); padding:10px 12px;
    background:var(--s2); color:var(--texte); border:1px solid var(--ligne-forte); border-radius:8px; box-shadow:var(--ombre-pop); }
  .qa-l { display:flex; align-items:center; gap:8px; margin:4px 0; font-size:13px; }
  .qa-l input[type=range] { flex:1; min-width:0; }
  .qa-l select { flex:1; }
  .qa-l .petit { min-width:58px; text-align:right; }
  @media (min-width:1101px) and (min-height:600px) {
    #v-qo100 .qa-zone { flex:1; min-height:0; }
    #v-qo100 .qa-spectre { flex:0 0 36%; height:auto; min-height:110px; max-height:280px; }
    #v-qo100 .qa-zone .tq-pano { min-height:150px; }
    /* The analyser carries the band plan and zooms to 5 kHz: the ruler and the ±25 kHz loupe give it their height,
       the upper cards take a third of the tab (they scroll inside), the signals heard stay on one line that scrolls in its frame. */
    #v-qo100 .tq-loupe, #v-qo100 .tq-reglette { display:none !important; }
    #v-qo100 .tq-haut { max-height:32% !important; }
    #v-qo100 .tq-signaux { flex-wrap:nowrap !important; overflow-x:auto; overflow-y:hidden; max-height:none !important; scrollbar-width:thin; padding-bottom:2px; }
    #v-qo100 .tq-signaux > * { flex:none; }
  }
  #v-qo100 .qa-zone:fullscreen, #v-qo100 .qa-zone.qa-plein { background:var(--fond, #06131A); padding:10px; box-sizing:border-box; display:flex; flex-direction:column; }
  #v-qo100 .qa-zone.qa-plein { position:fixed; inset:0; z-index:9000; }
  #v-qo100 .qa-zone:fullscreen .qa-spectre, #v-qo100 .qa-zone.qa-plein .qa-spectre { flex:0 0 38%; height:auto; max-height:none; }
  #v-qo100 .qa-zone:fullscreen .tq-pano, #v-qo100 .qa-zone.qa-plein .tq-pano { flex:1; height:auto; min-height:0; }
  /* In full screen, its own buttons: the settings and the way back. */
  .qa-dans { display:none; }
  #v-qo100 .qa-zone:fullscreen .qa-dans, #v-qo100 .qa-zone.qa-plein .qa-dans { display:flex; gap:6px; position:absolute; top:28px; right:18px; z-index:7; }
"""

    /**
     * The pure part: the pixel ↔ frequency mapping (the waterfall's 4 px
     * margins), the axis' step for a span, the compact line read back. Also
     * run by the tests (node).
     */
    const val PUR = """
/** Sky Hz to the canvas' x (CSS px), [b, t] the view, [w] the canvas' width: 4 px kept at each side. */
function qaX(f, b, t, w) { return 4 + (w - 8) * (f - b) / (t - b); }
/** The canvas' x back to sky Hz. */
function qaHz(px, b, t, w) { return b + (t - b) * (px - 4) / (w - 8); }
/** The axis' main step (Hz) for a view [span] Hz wide on [w] px, the labels [lw] px wide: the finest that leaves them room. */
function qaPas(span, w, lw) {
  const pas = [10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000, 200000];
  for (const p of pas) if ((w - 8) * p / span >= lw + 14) return p;
  return pas[pas.length - 1];
}
/** A tick's label: MHz of the downlink, as many decimals as the step needs (French comma). */
function qaEtiquette(f, pas) {
  const d = pas >= 1000 ? 3 : pas >= 100 ? 4 : 5;
  return (f / 1e6).toFixed(d).replace('.', ',');
}
/** The server's compact line ([PanadapterQo100.ligne]) read: its view, its floor, a dB a column (NaN where not covered); null when not one. */
function qaLit(buf) {
  if (!buf || buf.byteLength < 40) return null;
  const d = new DataView(buf);
  if (d.getUint8(0) !== 81 || d.getUint8(1) !== 65 || d.getUint8(2) !== 1) return null;
  const n = d.getUint16(36, true), base = d.getFloat32(24, true), pas = d.getFloat32(28, true);
  if (buf.byteLength < 40 + n) return null;
  const o = new Uint8Array(buf, 40, n), v = new Float32Array(n);
  for (let i = 0; i < n; i++) v[i] = o[i] === 255 ? NaN : base + o[i] * pas;
  return { num: d.getUint32(4, true), b: d.getFloat64(8, true), t: d.getFloat64(16, true), pl: d.getFloat32(32, true), fft: d.getUint16(38, true) * 8, inv: (d.getUint8(3) & 1) === 1, v: v };
}
/** The noise floor of a line seen without the server's (the panorama's JSON): its 30th percentile. */
function qaPlancher(v) {
  const a = []; for (const x of v) if (x === x) a.push(x);
  if (a.length < 8) return NaN;
  a.sort((p, q) => p - q); return a[Math.floor(a.length * 0.3)];
}
/** A zone's band [bas, haut] (sky Hz) on a canvas [w] wide for the view [b, t]: its x from and to, 3 px at least; null out of view. */
function qzPlace(bas, haut, b, t, w) {
  if (haut < b || bas > t) return null;
  let x0 = Math.max(4, qaX(bas, b, t, w)), x1 = Math.min(w - 4, qaX(haut, b, t, w));
  if (x1 - x0 < 3) { const c = (x0 + x1) / 2; x0 = c - 1.5; x1 = c + 1.5; }
  return [x0, x1];
}
/** The label for a band [larg] px wide: the full one when it fits there (or in [min] px for a narrow band), else the short one. [mes] measures. */
function qzTexte(etiq, court, larg, mes, min) {
  return mes(etiq) + 8 <= Math.max(larg, min || 0) ? etiq : (court || etiq);
}
/** The row (0 to [n] − 1) where a label [x0, x1] goes without touching those already placed in [rangs]; it is then taken. −1 when none is free. */
function qzRang(rangs, x0, x1, n) {
  for (let r = 0; r < n; r++) {
    const l = rangs[r] || (rangs[r] = []);
    if (!l.some(a => x0 < a[1] + 4 && x1 > a[0] - 4)) { l.push([x0, x1]); return r; }
  }
  return -1;
}
/** A picture under way breathes gently: 0 to 1 and back over 1.6 s. */
function qzPouls(ms) { return 0.5 + 0.5 * Math.sin(ms * 2 * Math.PI / 1600); }
/** The search's find: drawn fully, fading over its last 30 s, gone once [duree] s old. */
function qzFondu(ageS, duree) { return !(ageS >= 0) || ageS >= duree ? 0 : Math.min(1, (duree - ageS) / 30); }
/** A decoder's colour checked (#RRGGBB, else grey); darkened for the light theme's strokes and text. */
function qzCouleur(c, clair) {
  if (!/^#[0-9a-fA-F]{6}$/.test(c || '')) c = '#9AA7B4';
  if (!clair) return c;
  const n = parseInt(c.slice(1), 16), f = v => Math.round(v * 0.6);
  return 'rgb(' + f(n >> 16 & 255) + ',' + f(n >> 8 & 255) + ',' + f(n & 255) + ')';
}
/** The zone under [px] among [l] drawn on [w] px of the view [b, t]: the narrowest, 3 px of tolerance; null when none. */
function qzA(l, px, b, t, w) {
  let r = null, lr = Infinity;
  for (const z of l) {
    const p = qzPlace(z.bas, z.haut, b, t, w);
    if (!p || px < p[0] - 3 || px > p[1] + 3) continue;
    if (z.haut - z.bas < lr) { lr = z.haut - z.bas; r = z; }
  }
  return r;
}
/** A zone in words for its bubble (the dial put in by the page): the decoder, the mode, the progress, the live mark. */
function qzMots(z) {
  const l = [z.nom];
  if (z.mode) l.push(z.mode);
  if (z.enCours && z.hauteur) l.push(z.lignes + '/' + z.hauteur + ' lignes (' + z.progres + ' %)');
  else if (z.hauteur != null) l.push('à l’écoute, pas d’image en cours');
  if (z.note != null) l.push('note ' + z.note + '/100');
  if (z.ecoute) l.push('son de ce canal au haut-parleur');
  return l;
}
"""

    const val SCRIPT = """
// ------------------------------------------------------------------ QO-100 analyser: spectrum over the waterfall (AnalyseurQo100Js)
$PUR
const QA_DEF = { pal: 'turbo', auto: true, contraste: 40, lum: 0, vitesse: 10, moy: 0.6, crete: false, zones: true };
const QA_REG = Object.assign({}, QA_DEF);
try { const s = JSON.parse(localStorage.getItem('qo-analyseur') || '{}'); for (const k in QA_DEF) if (typeof s[k] === typeof QA_DEF[k]) QA_REG[k] = s[k]; } catch (x) {}
// [lignes] newest first; [ema]/[crete] the spectrum's average and held peaks for the view [cle]; [fige] the floor kept when « auto » is off.
const QA = { ws: null, live: false, essai: 0, vueEnvoyee: '', lignes: [], ema: null, crete: null, cle: '', tCrete: 0, plancher: NaN, fft: 0, cpu: 0,
  balises: [], chute: null, chuteCle: '', chuteLo: NaN, imgLigne: null, echelle: null, fige: NaN, dessin: false, cur: null };
const QA_MAX = 900;
const QA_TURBO = [[48, 18, 59], [70, 107, 227], [40, 187, 236], [49, 242, 153], [162, 252, 60], [237, 208, 58], [251, 128, 34], [208, 47, 5], [122, 4, 3]];
function qaClair() { try { return qoClair(); } catch (x) { return false; } }
/** The waterfall's 256 colours (ABGR words) for the palette chosen, in this theme. */
const QA_LUT = {};
function qaLut() {
  const clair = qaClair(), k = QA_REG.pal + '|' + clair;
  if (QA_LUT[k]) return QA_LUT[k];
  let p = QA_REG.pal === 'classique' && typeof FTV_STOPS_SOMBRE !== 'undefined' ? (clair ? FTV_STOPS_CLAIR : FTV_STOPS_SOMBRE)
    : QA_REG.pal === 'turbo' ? QA_TURBO : (PALETTES[QA_REG.pal] || PALETTES.viridis)[1];
  // Grey in the light theme: dark signals on a light ground.
  if (QA_REG.pal === 'gris' && clair) p = p.slice().reverse();
  const t = new Uint32Array(257);
  for (let i = 0; i < 256; i++) {
    const q = i / 255 * (p.length - 1), a = Math.min(p.length - 2, Math.floor(q)), f = q - a, c = j => Math.round(p[a][j] + (p[a + 1][j] - p[a][j]) * f);
    t[i] = (255 << 24 | c(2) << 16 | c(1) << 8 | c(0)) >>> 0;
  }
  t[256] = clair ? (255 << 24 | 214 << 16 | 206 << 8 | 200) >>> 0 : (255 << 24 | 20 << 16 | 14 << 8 | 10) >>> 0;
  return (QA_LUT[k] = t);
}
function qaGarde() { try { localStorage.setItem('qo-analyseur', JSON.stringify(QA_REG)); } catch (x) {} }
function qaRegle(k, v) {
  if (k === 'auto' && !v) QA.fige = QA.plancher;
  QA_REG[k] = v; qaGarde(); qaReglagesRend();
  if (k === 'vitesse') qaEnvoieVue(true);
  if (k === 'moy' || k === 'crete') { QA.crete = null; }
  if (k === 'zones') { QZ.d = null; if (v) qzTic(); }
  QA.chuteCle = ''; qaPlanifie();
}
function qaReglagesRend() {
  g('qa-pal').value = QA_REG.pal; g('qa-auto').checked = QA_REG.auto; g('qa-crete').checked = QA_REG.crete; g('qa-zones').checked = QA_REG.zones;
  for (const k of ['contraste', 'lum', 'vitesse', 'moy']) g('qa-' + k).value = String(QA_REG[k]);
  txt('qa-contraste-v', QA_REG.contraste + ' dB'); txt('qa-lum-v', (QA_REG.lum > 0 ? '+' : '') + QA_REG.lum + ' dB');
  txt('qa-vitesse-v', QA_REG.vitesse + ' l/s'); txt('qa-moy-v', QA_REG.moy ? Math.round(QA_REG.moy * 100) + ' %' : 'aucune');
  qaInfo();
}
function qaInfo() {
  const e = g('qa-info'); if (!e) return;
  txt('qa-info', QA.live ? 'FFT ' + Math.round(QA.fft / 1024) + 'k · plancher ' + (QA.plancher === QA.plancher ? QA.plancher.toFixed(1).replace('.', ',') + ' dB' : '—') + (QA.cpu ? ' · ' + String(QA.cpu).replace('.', ',') + ' % CPU' : '')
    : 'lignes du panorama (sans flux rapide)');
}
function qaReglages(ouvre) {
  const d = g('qa-reg'), o = ouvre === undefined ? !d.open : ouvre;
  if (o) { qaReglagesRend(); if (!d.open) d.show(); } else if (d.open) d.close();
  g('qa-b-reg').setAttribute('aria-expanded', String(o));
}
/** Full screen; where the browser refuses it, the analyser laid over the whole window instead (Échap or the button to come back). */
function qaPleinEcran() {
  const z = g('qa-zone');
  if (document.fullscreenElement) { document.exitFullscreen(); return; }
  if (z.classList.contains('qa-plein')) { qaPleinFenetre(false); return; }
  if (z.requestFullscreen) z.requestFullscreen().catch(() => qaPleinFenetre(true)); else qaPleinFenetre(true);
}
function qaPleinFenetre(on) {
  g('qa-zone').classList.toggle('qa-plein', on);
  g('qa-b-plein').innerHTML = on ? '⛶<span>Quitter</span>' : '⛶<span>Plein écran</span>';
  QA.chuteCle = ''; setTimeout(() => { qaEnvoieVue(true); qaPlanifie(); }, 60);
}
document.addEventListener('keydown', ev => { if (ev.key === 'Escape' && g('qa-zone') && g('qa-zone').classList.contains('qa-plein')) qaPleinFenetre(false); });
document.addEventListener('fullscreenchange', () => { QA.chuteCle = ''; g('qa-b-plein').innerHTML = document.fullscreenElement ? '⛶<span>Quitter</span>' : '⛶<span>Plein écran</span>'; setTimeout(() => { qaEnvoieVue(true); qaPlanifie(); }, 60); });

// ---- the stream: a WebSocket while the QO-100 tab is in view; closed when it leaves
function qaUrl() { return (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + location.pathname.replace(/[^/]*$/, '') + 'api/qo100/analyseur/ws'; }
function qaConnecte() {
  const voir = !g('v-qo100').hidden && !document.hidden;
  if (!voir) { if (QA.ws) { try { QA.ws.close(); } catch (x) {} QA.ws = null; QA.live = false; } return; }
  if (QA.ws || typeof WebSocket === 'undefined' || Date.now() < QA.essai) return;
  let ws; try { ws = new WebSocket(qaUrl()); } catch (x) { QA.essai = Date.now() + 10000; return; }
  ws.binaryType = 'arraybuffer'; QA.ws = ws; QA.vueEnvoyee = '';
  ws.onopen = () => qaEnvoieVue(true);
  ws.onmessage = ev => {
    if (typeof ev.data === 'string') { try { qaEtat(JSON.parse(ev.data)); } catch (x) {} return; }
    const l = qaLit(ev.data); if (!l) return;
    if (!QA.live) { QA.live = true; QA.lignes = []; QA.chuteCle = ''; }
    qaAjoute(l);
  };
  ws.onclose = () => { if (QA.ws === ws) { QA.ws = null; QA.live = false; QA.essai = Date.now() + 3000; qaInfo(); } };
  ws.onerror = () => {};
}
function qaEtat(m) {
  if (m.t !== 'etat') return;
  QA.fft = m.fft || QA.fft; QA.cpu = m.cpu || 0; QA.balises = m.balises || [];
  qaInfo();
}
/** The view (the waterfall's window, its width in device pixels, the pace) told to the server when it changes. */
function qaEnvoieVue(force) {
  const ws = QA.ws; if (!ws || ws.readyState !== 1 || typeof tqFenetre !== 'function') return;
  const fz = tqFenetre(); if (!fz) return;
  const c = g('o-pano'), n = Math.max(64, Math.min(4096, Math.round(c.clientWidth * (window.devicePixelRatio || 1))));
  const v = JSON.stringify({ bas: Math.round(fz.b), haut: Math.round(fz.t), n: n, v: QA_REG.vitesse });
  if (!force && v === QA.vueEnvoyee) return;
  QA.vueEnvoyee = v; try { ws.send(v); } catch (x) {}
}
/** A line from the panorama's JSON (no stream: the phone, an older server). */
function qaLigneJson(cols, b, t) {
  if (QA.live || !cols) return;
  const v = new Float32Array(cols.length); for (let i = 0; i < cols.length; i++) v[i] = cols[i] == null ? NaN : cols[i];
  qaAjoute({ b: b, t: t, v: v, pl: qaPlancher(v), fft: 16384 });
}
function qaAjoute(l) {
  QA.lignes.unshift(l); if (QA.lignes.length > QA_MAX) QA.lignes.length = QA_MAX;
  if (l.pl === l.pl) QA.plancher = QA.plancher === QA.plancher ? QA.plancher + 0.2 * (l.pl - QA.plancher) : l.pl;
  QA.fft = l.fft || QA.fft;
  // The average and the peaks, for this view only (a new view starts them again).
  const cle = l.b + '|' + l.t + '|' + l.v.length, a = 1 - QA_REG.moy, now = performance.now();
  if (cle !== QA.cle || !QA.ema) { QA.cle = cle; QA.ema = Float32Array.from(l.v); QA.crete = null; }
  else for (let i = 0; i < l.v.length; i++) { const x = l.v[i], e = QA.ema[i]; QA.ema[i] = x !== x ? x : e !== e ? x : e + a * (x - e); }
  if (QA_REG.crete) {
    const dt = QA.tCrete ? (now - QA.tCrete) / 1000 : 0, chute = 3 * dt;
    if (!QA.crete || QA.crete.length !== l.v.length) QA.crete = Float32Array.from(QA.ema);
    else for (let i = 0; i < l.v.length; i++) { const e = QA.ema[i], c = QA.crete[i] - chute; QA.crete[i] = e !== e ? NaN : c === c && c > e ? c : e; }
  }
  QA.tCrete = now;
  qaChuteLigne(l);
  qaPlanifie();
}
function qaPlanifie() {
  if (QA.dessin) return;
  QA.dessin = true;
  requestAnimationFrame(() => { QA.dessin = false; if (!g('v-qo100').hidden) { dessinePano(); } });
}
/** The waterfall's dB range: from the floor (auto), or the floor kept when « auto » was unticked; the two sliders on top. */
function qaPlage() {
  // « auto »: the floor as last taken by the picture (it follows when the floor moves over 1.5 dB, see qaChuteDessine).
  let pl = QA_REG.auto ? (QA.chuteLo === QA.chuteLo ? QA.chuteLo : QA.plancher) : (QA.fige === QA.fige ? QA.fige : QA.plancher);
  if (pl !== pl) pl = -100;
  const lo = pl - 2 - QA_REG.lum;
  return [lo, lo + QA_REG.contraste];
}

// ---- the waterfall: an image of its own, shifted by a copy at each line
function qaChuteTaille(w, h) {
  const dpr = window.devicePixelRatio || 1, W = Math.max(1, Math.round(w * dpr)), H = Math.max(1, Math.round(h * dpr));
  if (!QA.chute) QA.chute = document.createElement('canvas');
  if (QA.chute.width !== W || QA.chute.height !== H) { QA.chute.width = W; QA.chute.height = H; QA.chuteCle = ''; }
  return [W, H, Math.max(1, Math.round(dpr))];
}
/** One line painted into [u] (a row of [W] words) for the view [b, t]. */
function qaPeint(u, o, W, l, b, t, lut, k1, k0) {
  const n = l.v.length, kk = n / (l.t - l.b), vide = lut[256];
  for (let xx = 0; xx < W; xx++) {
    const i = Math.floor((b + (t - b) * (xx + .5) / W - l.b) * kk), v = i >= 0 && i < n ? l.v[i] : NaN;
    if (v !== v) { u[o + xx] = vide; continue; }
    let k = v * k1 + k0; k = k < 0 ? 0 : k > 255 ? 255 : k | 0; u[o + xx] = lut[k];
  }
}
function qaChuteCle(b, t, W, H) {
  const [lo, hi] = qaPlage();
  return [b, t, W, H, QA_REG.pal, QA_REG.contraste, QA_REG.lum, QA_REG.auto, qaClair(), Math.round(lo)].join('|');
}
/** A new line: when nothing else changed, the picture moves down by a copy and only the new row is painted. */
function qaChuteLigne(l) {
  if (!QA.chute || !QA.chuteCle || typeof tqFenetre !== 'function') return;
  const fz = tqFenetre(); if (!fz) return;
  const W = QA.chute.width, H = QA.chute.height, rh = Math.max(1, Math.round(window.devicePixelRatio || 1));
  if (qaChuteCle(fz.b, fz.t, W, H) !== QA.chuteCle) { QA.chuteCle = ''; return; }
  const x = QA.chute.getContext('2d');
  x.drawImage(QA.chute, 0, 0, W, H - rh, 0, rh, W, H - rh);
  if (!QA.imgLigne || QA.imgLigne.width !== W || QA.imgLigne.height !== rh) QA.imgLigne = x.createImageData(W, rh);
  const u = new Uint32Array(QA.imgLigne.data.buffer), [lo, hi] = qaPlage(), k1 = 255 / Math.max(1, hi - lo), lut = qaLut();
  qaPeint(u, 0, W, l, fz.b, fz.t, lut, k1, -lo * k1);
  for (let r = 1; r < rh; r++) u.copyWithin(r * W, 0, W);
  x.putImageData(QA.imgLigne, 0, 0);
}
/** The whole picture made again from the lines kept: only when the view, the size, the palette or the levels changed. */
function qaChuteRefait(b, t, W, H) {
  const x = QA.chute.getContext('2d'), img = x.createImageData(W, H), u = new Uint32Array(img.data.buffer);
  const rh = Math.max(1, Math.round(window.devicePixelRatio || 1)), [lo, hi] = qaPlage(), k1 = 255 / Math.max(1, hi - lo), lut = qaLut();
  for (let yy = 0; yy < H; yy += rh) {
    const l = QA.lignes[yy / rh | 0];
    if (!l) { u.fill(lut[256], yy * W); break; }
    qaPeint(u, yy * W, W, l, b, t, lut, k1, -lo * k1);
    for (let r = 1; r < rh && yy + r < H; r++) u.copyWithin((yy + r) * W, yy * W, yy * W + W);
  }
  x.putImageData(img, 0, 0);
  QA.chuteCle = qaChuteCle(b, t, W, H);
}
/** Called by the waterfall's drawing: its picture into [x] at (x0, y0, w, h). */
function qaChuteDessine(x, x0, y0, w, h, b, t) {
  if (!QA.lignes.length) return false;
  const [W, H] = qaChuteTaille(w, h);
  // The floor followed only when it moved over 1.5 dB: the picture is not made again at each line for a fraction of a dB.
  if (QA_REG.auto && QA.plancher === QA.plancher && !(Math.abs(QA.plancher - QA.chuteLo) < 1.5)) { QA.chuteLo = QA.plancher; QA.chuteCle = ''; }
  if (QA.chuteCle !== qaChuteCle(b, t, W, H)) qaChuteRefait(b, t, W, H);
  x.imageSmoothingEnabled = false;
  x.drawImage(QA.chute, x0, y0, w, h);
  return true;
}

// ---- what is under the pointer
/** The level at sky [hz] in the newest line (averaged when chosen), and how far above the floor. */
function qaNiveau(hz) {
  const l = QA.lignes[0]; if (!l) return null;
  const i = Math.floor((hz - l.b) / (l.t - l.b) * l.v.length);
  if (i < 0 || i >= l.v.length) return null;
  const v = QA.ema && QA.ema.length === l.v.length && QA_REG.moy ? QA.ema[i] : l.v[i];
  return v === v ? { db: v, sb: QA.plancher === QA.plancher ? v - QA.plancher : null } : null;
}
function qaNiveauTxt(hz) {
  const n = qaNiveau(hz); if (!n) return '';
  return ' · ' + n.db.toFixed(1).replace('.', ',') + ' dB' + (n.sb != null ? ' · S/B ' + n.sb.toFixed(1).replace('.', ',') + ' dB' : '');
}
/** The receiver's passband in the sky: [low, centre, high] (USB above the dial, LSB below, else around it). */
function qaBande() {
  if (!O) return null;
  const r = TQ && TQ.recepteur, m = (r && r.mode) || 'USB', w = (r && r.largeur) || 2700, d = O.descente;
  return m === 'USB' ? [d, d + w / 2, d + w] : m === 'LSB' ? [d - w, d - w / 2, d] : [d - w / 2, d, d + w / 2];
}
/** The passband drawn on a canvas: a translucent zone, its centre dashed, its edges. */
function qaDessineBande(x, X, b, t, y0, h, clair) {
  const p = qaBande(); if (!p || p[2] < b || p[0] > t) return;
  const a = X(p[0]), z = X(p[2]), c = X(p[1]);
  // The main decoder's zone, when drawn, is that fill already.
  if (!qzRecepteur()) { x.fillStyle = clair ? 'rgba(22,32,42,.10)' : 'rgba(255,255,255,.10)'; x.fillRect(a, y0, Math.max(2, z - a), h); }
  x.strokeStyle = clair ? 'rgba(22,32,42,.55)' : 'rgba(255,255,255,.55)'; x.lineWidth = 1;
  x.beginPath(); x.moveTo(Math.round(a) + .5, y0); x.lineTo(Math.round(a) + .5, y0 + h); x.moveTo(Math.round(z) + .5, y0); x.lineTo(Math.round(z) + .5, y0 + h); x.stroke();
  x.setLineDash([2, 3]); x.beginPath(); x.moveTo(Math.round(c) + .5, y0); x.lineTo(Math.round(c) + .5, y0 + h); x.stroke(); x.setLineDash([]);
}

// ---- the spectrum
const QA_PLAN = 12, QA_AXE = 18;
const QA_SSTV = [10489901200, 10489902300];
function qaDessineSpectre() {
  const c = g('o-spectre'); if (!c || !OP || g('v-qo100').hidden) return;
  const [x, w, h] = toile(c), clair = qaClair(), fz = tqFenetre(); if (!fz) return;
  const b = fz.b, t = fz.t, X = f => qaX(f, b, t, w);
  const fond = clair ? '#F4F7FA' : '#071820', encre = clair ? 'rgba(22,32,42,.85)' : 'rgba(232,240,247,.82)', grille = clair ? 'rgba(22,32,42,.09)' : 'rgba(232,240,247,.08)';
  x.fillStyle = fond; x.fillRect(0, 0, w, h);
  const y0 = QA_PLAN + 2, ya = h - QA_AXE, hc = Math.max(10, ya - y0);
  // The vertical scale: from under the floor to over the strongest, eased.
  const l = QA.lignes[0], d = l ? (QA_REG.moy && QA.ema && QA.ema.length === l.v.length ? QA.ema : l.v) : null;
  let mx = -1e9; if (d) for (const v of d) if (v === v && v > mx) mx = v;
  const pl = QA.plancher === QA.plancher ? QA.plancher : -100;
  const lo = pl - 10, hiV = Math.max(pl + 40, Math.ceil((mx + 6) / 10) * 10);
  QA.echelle = QA.echelle && Math.abs(QA.echelle[0] - lo) < 30 ? [QA.echelle[0] + 0.15 * (lo - QA.echelle[0]), QA.echelle[1] + 0.15 * (hiV - QA.echelle[1])] : [lo, hiV];
  const [e0, e1] = QA.echelle, Y = v => y0 + hc - (v - e0) / (e1 - e0) * hc;
  // The dB grid, every 10 dB, discreet.
  x.font = '10px Drapeaux,system-ui'; x.textBaseline = 'middle'; x.textAlign = 'left'; x.lineWidth = 1;
  for (let v = Math.ceil(e0 / 10) * 10; v <= e1; v += 10) {
    const y = Math.round(Y(v)) + .5; if (y < y0 + 4 || y > ya - 2) continue;
    x.strokeStyle = grille; x.beginPath(); x.moveTo(0, y); x.lineTo(w, y); x.stroke();
    x.fillStyle = clair ? 'rgba(22,32,42,.5)' : 'rgba(232,240,247,.45)'; x.fillText(String(v).replace('-', '−'), 6, y - 6);
  }
  // The band plan on top: a coloured strip and its names; the SSTV spot marked.
  x.font = '600 9px Drapeaux,system-ui'; x.textAlign = 'center'; x.textBaseline = 'middle';
  for (const s of OP.segments) {
    if (s.haut < b || s.bas > t) continue;
    const a = X(Math.max(b, s.bas)), z = X(Math.min(t, s.haut)), coul = COUL_USAGE[s.usage] || '#9AA7B4';
    x.fillStyle = coul; x.globalAlpha = s.usage === 'URGENCE' ? 1 : clair ? .5 : .62; x.fillRect(a, 0, Math.max(1, z - a - 1), QA_PLAN); x.globalAlpha = 1;
    const nom = z - a > x.measureText(s.nom || '').width + 8 ? s.nom : QO_PLAN_NOM[s.usage] || '';
    if (nom && z - a > x.measureText(nom).width + 6) { x.fillStyle = '#06131A'; x.fillText(nom, (a + z) / 2, QA_PLAN / 2 + .5); }
  }
  if (QA_SSTV[1] >= b && QA_SSTV[0] <= t) {
    const a = X(QA_SSTV[0]), z = Math.max(a + 3, X(QA_SSTV[1]));
    x.fillStyle = '#FFB454'; x.fillRect(a, QA_PLAN - 3, z - a, 3);
    x.font = '600 9px Drapeaux,system-ui'; x.fillText('SSTV', (a + z) / 2, QA_PLAN + 7);
  }
  qzDessine(x, w, b, t, y0, hc, clair, true);
  qaDessineBande(x, X, b, t, y0, hc, clair);
  qzFouille(x, w, b, t, y0, clair);
  qzTrouvaille(x, w, b, t, y0, hc, clair);
  qaEtiquettes(x, w, X, b, t, y0, hc, clair);
  if (d) {
    const n = d.length, px = i => X(l.b + (i + .5) * (l.t - l.b) / n);
    // The curve, smoothed (through the midpoints), filled with a gradient down to the axis.
    const trace = (arr, remplir) => {
      x.beginPath(); let ouvert = false, x0 = 0, xp = 0, yp = 0;
      const ferme = () => { if (ouvert && remplir) { x.lineTo(xp, ya); x.lineTo(x0, ya); x.closePath(); } ouvert = false; };
      for (let i = 0; i < n; i++) {
        const v = arr[i]; if (v !== v) { ferme(); continue; }
        const xx = px(i), yy = Math.max(y0, Math.min(ya, Y(v)));
        if (!ouvert) { if (remplir) { x.moveTo(xx, ya); x.lineTo(xx, yy); } else x.moveTo(xx, yy); x0 = xx; ouvert = true; }
        else x.quadraticCurveTo(xp, yp, (xp + xx) / 2, (yp + yy) / 2);
        xp = xx; yp = yy;
      }
      if (ouvert) { x.lineTo(xp, yp); ferme(); }
    };
    const gr = x.createLinearGradient(0, y0, 0, ya);
    gr.addColorStop(0, clair ? 'rgba(0,140,160,.45)' : 'rgba(63,224,200,.50)'); gr.addColorStop(1, clair ? 'rgba(0,140,160,.04)' : 'rgba(63,224,200,.03)');
    trace(d, true); x.fillStyle = gr; x.fill();
    trace(d, false); x.strokeStyle = clair ? '#007C8C' : '#3FE0C8'; x.lineWidth = 1.2; x.stroke();
    if (QA_REG.crete && QA.crete && QA.crete.length === n) { trace(QA.crete, false); x.strokeStyle = clair ? 'rgba(190,90,0,.75)' : 'rgba(255,180,84,.75)'; x.lineWidth = 1; x.stroke(); }
    x.lineWidth = 1;
  }
  // The zones' labels at the spectrum's foot (the signals' are at its top).
  // One row only on a short spectrum: the curve stays visible.
  qzEtiquettes(x, w, b, t, ya - 9, -1, clair, false, hc < 110 ? 1 : 2);
  // The noise floor: dashed, its value at the right.
  if (QA.plancher === QA.plancher) {
    const y = Math.round(Y(QA.plancher)) + .5;
    x.strokeStyle = clair ? 'rgba(160,40,40,.6)' : 'rgba(255,120,110,.6)'; x.setLineDash([4, 4]); x.beginPath(); x.moveTo(4, y); x.lineTo(w - 4, y); x.stroke(); x.setLineDash([]);
    x.font = '10px Drapeaux,system-ui'; x.textAlign = 'right'; x.textBaseline = 'bottom'; x.fillStyle = x.strokeStyle;
    x.fillText('plancher ' + QA.plancher.toFixed(1).replace('.', ',').replace('-', '−') + ' dB', w - 6, y - 2);
  }
  // The beacons: their mark and their measured offset.
  x.font = '600 10px Drapeaux,system-ui'; x.textBaseline = 'top';
  const bal = {}; for (const m of QA.balises) bal[m.hz] = m;
  let finBal = -1e9;
  for (const s of OP.segments) if (s.usage === 'BALISE' && s.repere && s.repere >= b && s.repere <= t) {
    const px = X(s.repere), m = bal[s.repere];
    x.strokeStyle = 'rgba(229,72,77,.85)'; x.setLineDash([3, 3]); x.beginPath(); x.moveTo(Math.round(px) + .5, y0 + 4); x.lineTo(Math.round(px) + .5, ya); x.stroke(); x.setLineDash([]);
    const e = m && m.ecart != null ? (m.ecart > 0 ? '+' : m.ecart < 0 ? '−' : '±') + Math.abs(m.ecart) + ' Hz' : '';
    const tx = 'balise' + (e ? ' ' + e : ''), tw = x.measureText(tx).width, droite = px > w - tw - 12;
    const xa = droite ? px - 4 - tw : px + 4;
    // Two beacons close together (the multimedia one and the upper one): the second label only when it has room.
    if (xa < finBal + 6) continue;
    finBal = xa + tw;
    // Under the signals' labels when one is there.
    let yb = y0 + 6;
    while (yb < ya - 24 && (QA.boites || []).some(q => xa < q.x1 + 3 && xa + tw > q.x0 - 3 && yb < q.y1 + 2 && yb + 11 > q.y0 - 2)) yb += 16;
    x.textAlign = 'left'; x.fillStyle = '#E5484D'; x.fillText(tx, xa, yb);
  }
  // The VFO: a line and a tab.
  if (O && O.descente >= b && O.descente <= t) {
    const v = Math.round(X(O.descente)) + .5;
    x.strokeStyle = clair ? 'rgba(22,32,42,.9)' : 'rgba(255,255,255,.9)'; x.lineWidth = 1.5; x.beginPath(); x.moveTo(v, y0); x.lineTo(v, ya); x.stroke(); x.lineWidth = 1;
  }
  // The frequency axis: MHz of the downlink, its step following the zoom and the width.
  x.fillStyle = fond; x.fillRect(0, ya, w, QA_AXE);
  x.strokeStyle = encre; x.fillStyle = encre; x.font = '10px Drapeaux,system-ui'; x.textAlign = 'center'; x.textBaseline = 'alphabetic';
  const span = t - b, lw = x.measureText(qaEtiquette(t, 1000) + '0').width, pas = qaPas(span, w, lw), fin = pas / (pas % 5000 === 0 || pas % 500 === 0 || pas % 50 === 0 ? 5 : 4);
  x.beginPath(); x.moveTo(0, ya + .5); x.lineTo(w, ya + .5); x.stroke();
  for (let f = Math.ceil(b / fin) * fin; f <= t; f += fin) {
    const px = Math.round(X(f)) + .5, grand = Math.abs(f / pas - Math.round(f / pas)) < 1e-6;
    x.beginPath(); x.moveTo(px, ya); x.lineTo(px, ya + (grand ? 5 : 2)); x.stroke();
    if (grand && px > lw / 2 + 2 && px < w - lw / 2 - 2) x.fillText(qaEtiquette(f, pas), px, ya + 15);
  }
  // The cursor.
  if (QA.cur != null && QA.cur >= 4 && QA.cur <= w - 4) { x.strokeStyle = clair ? 'rgba(22,32,42,.5)' : 'rgba(255,255,255,.45)'; x.setLineDash([2, 2]); x.beginPath(); x.moveTo(QA.cur + .5, y0); x.lineTo(QA.cur + .5, ya); x.stroke(); x.setLineDash([]); }
}

/**
 * The recognised signals on the spectrum: a coloured mark at their width under the band plan, and one short label each
 * (« ▶ » on what a decoder reads), the strongest first; a label without room is left out (its detail on hover). They fade in and out.
 */
function qaEtiquettes(x, w, X, b, t, y0, hc, clair) {
  QA.boites = [];
  if (typeof TQE === 'undefined' || !TQE.size) return;
  const k = tqCorr(), rangs = [], nr = hc >= 120 ? 2 : 1;
  x.font = '600 10px Drapeaux,system-ui'; x.textBaseline = 'middle'; x.textAlign = 'left';
  [...TQE.values()].sort((p, q) => q.s.snrDb - p.s.snrDb).forEach(e => {
    const s = e.s, f = s.hz + k; if (f < b || f > t) return;
    const coul = tqCoul(s), cx = X(f), lw = Math.max(3, (w - 8) * s.largeurHz / (t - b));
    x.globalAlpha = e.a * (0.6 + 0.4 * Math.max(0, Math.min(1, s.confiance)));
    x.fillStyle = coul; x.fillRect(cx - lw / 2, y0, lw, 2);
    const dec = !!TQ_DECODABLE[s.type || s.classe], tx = (s.picto ? s.picto + ' ' : '') + tqCourt(s);
    const w1 = x.measureText(tx).width + 8, w2 = dec ? 15 : 0, tw = w1 + w2, x0 = Math.max(2, Math.min(w - tw - 2, cx - tw / 2));
    let r = 0;
    while (r < nr && (rangs[r] || []).some(a => x0 < a[1] + 4 && x0 + tw > a[0] - 4)) r++;
    if (r >= nr) { x.globalAlpha = 1; return; }
    (rangs[r] = rangs[r] || []).push([x0, x0 + tw]);
    const y = y0 + 5 + r * 16;
    x.fillStyle = clair ? 'rgba(255,255,255,.92)' : 'rgba(6,19,26,.82)';
    x.beginPath(); x.roundRect ? x.roundRect(x0, y, tw, 13, 3) : x.rect(x0, y, tw, 13); x.fill();
    x.strokeStyle = coul; x.lineWidth = 1; x.beginPath(); x.roundRect ? x.roundRect(x0 + .5, y + .5, tw - 1, 12, 3) : x.rect(x0 + .5, y + .5, tw - 1, 12); x.stroke();
    x.fillStyle = clair ? '#16202A' : coul; x.fillText(tx, x0 + 4, y + 7);
    if (dec) { x.fillStyle = coul; x.fillRect(x0 + w1, y + 1, w2 - 1, 11); x.fillStyle = '#06131A'; x.fillText('▶', x0 + w1 + 3, y + 7); }
    x.globalAlpha = 1;
    QA.boites.push({ x0: x0, x1: x0 + tw, xd: dec ? x0 + w1 : x0 + tw, y0: y, y1: y + 13, s: s });
  });
  x.textBaseline = 'alphabetic';
}
/** The label under a point of the spectrum, and whether on its « ▶ » part. */
function qaBoiteA(px, py) {
  for (let i = (QA.boites || []).length - 1; i >= 0; i--) { const q = QA.boites[i]; if (px >= q.x0 && px <= q.x1 && py >= q.y0 - 1 && py <= q.y1 + 1) return { s: q.s, decode: px >= q.xd }; }
  return null;
}
/** The recognised signal at sky [hz] (within its width and a few pixels), for the bubble's detail. */
function qaSignalA(hz, hzParPx) {
  if (typeof tqNommes !== 'function') return null;
  const k = tqCorr(), tol = hzParPx * 4;
  const s = tqNommes().filter(q => Math.abs(q.hz + k - hz) <= q.largeurHz / 2 + tol).sort((p, q) => Math.abs(p.hz + k - hz) - Math.abs(q.hz + k - hz))[0];
  return s ? { s: s, decode: false } : null;
}
/** A signal's detail, as the bubble shows it. */
function qaDetail(q, hz) {
  const s = q.s;
  return (s.picto ? s.picto + ' ' : '') + '<b>' + esc(tqNom(s)) + '</b>' + (s.texte ? ' · ' + esc(s.texte) : '') + ' · ' + qFmt(Math.round(s.hz + tqCorr())) + esc(qaNiveauTxt(hz)) +
    (s.ligne ? '<br><i>' + esc(s.ligne) + '</i>' : '') + '<br>' + (q.decode ? 'clic : le décoder sur un canal à part' : 'clic : y accorder le récepteur') + ' · sûr à ' + Math.round(s.confiance * 100) + ' %';
}

// ---- « Zones en réception »: what receives now, translucent bands over the spectrum and the waterfall
// [d] the server's last answer, [recu] when it came (an old one is not drawn), [enCours] a picture under way (the band breathes).
const QZ = { d: null, recu: 0, enCours: false };
async function qzTic() {
  if (!QA_REG.zones || document.hidden || !g('v-qo100') || g('v-qo100').hidden) return;
  let j = null;
  try { j = await (await fetch('api/qo100/zones')).json(); } catch (x) { return; }
  if (!j || !Array.isArray(j.zones)) return;
  QZ.d = j; QZ.recu = performance.now(); QZ.enCours = j.zones.some(z => z.enCours);
  qaPlanifie();
}
function qzFrais() { return QA_REG.zones && QZ.d && QZ.d.recoit && performance.now() - QZ.recu < 6000; }
/** The zones to draw; the main decoder's band follows the dial at once (the page knows it before the next answer). */
function qzZones() {
  if (!qzFrais()) return [];
  const k = typeof O !== 'undefined' && O && O.descente ? O.descente : 0;
  return QZ.d.zones.map(z => (z.type === 'principal' || z.type === 'parallele') && k && k !== z.cadran
    ? Object.assign({}, z, { bas: z.bas + k - z.cadran, haut: z.haut + k - z.cadran, cadran: k }) : z);
}
/** The receiver's passband is drawn as a decoder's zone. */
function qzRecepteur() { return qzZones().some(z => z.type === 'principal' || z.type === 'parallele'); }
/** The zones draw « Décodeurs multiples » themselves (their markers are left out). */
function qzActif() { return !!qzFrais(); }
/** The bands on a canvas [w] wide from [y0], [h] high: translucent, an outline at each edge (stronger for the main decoder), a cap of colour. */
function qzDessine(x, w, b, t, y0, h, clair, spectre) {
  const l = qzZones(); if (!l.length) return;
  const pouls = QZ.enCours ? qzPouls(performance.now()) : 0;
  for (const z of l) {
    const p = qzPlace(z.bas, z.haut, b, t, w); if (!p) continue;
    const c = qzCouleur(z.couleur, false), e = qzCouleur(z.couleur, clair), lw = p[1] - p[0];
    x.globalAlpha = (clair ? .15 : .12) * (spectre ? 1 : .8) * (z.principal ? 1.35 : 1) * (z.enCours ? .7 + .7 * pouls : 1);
    x.fillStyle = c; x.fillRect(p[0], y0, lw, h);
    x.globalAlpha = z.enCours ? .65 + .35 * pouls : .85; x.strokeStyle = e; x.lineWidth = z.principal ? 2 : 1;
    if (z.type === 'multiple' || z.type === 'skimmer') x.setLineDash([4, 3]);
    const o = z.principal ? 1 : .5;
    x.beginPath(); x.moveTo(Math.round(p[0]) + o, y0); x.lineTo(Math.round(p[0]) + o, y0 + h);
    if (lw > 3) { x.moveTo(Math.round(p[1]) - o, y0); x.lineTo(Math.round(p[1]) - o, y0 + h); }
    x.stroke(); x.setLineDash([]);
    x.globalAlpha = .9; x.fillStyle = e; x.fillRect(p[0], y0, lw, z.principal ? 3 : 2);
    x.globalAlpha = 1; x.lineWidth = 1;
  }
}
/**
 * The bands' labels: rows from [yb] upwards ([sens] −1, the spectrum's foot) or downwards (+1, the waterfall's top), the main
 * decoder's placed first; [n] rows at most, a label without room is left out (its detail on hover). [trouvaille]: the search's find named there too.
 */
function qzEtiquettes(x, w, b, t, yb, sens, clair, trouvaille, n) {
  const l = qzZones(); if (!l.length && !trouvaille) return;
  x.font = '600 10px Drapeaux,system-ui'; x.textBaseline = 'middle'; x.textAlign = 'left';
  const rangs = [], mes = s => x.measureText(s).width;
  const boite = (tx, cx, coul, fort, alpha) => {
    const tw = mes(tx) + 8, x0 = Math.max(2, Math.min(w - tw - 2, cx - tw / 2)), r = qzRang(rangs, x0, x0 + tw, n);
    if (r < 0) return;
    const y = yb + sens * r * 16 - 6;
    x.globalAlpha = alpha;
    x.fillStyle = clair ? 'rgba(255,255,255,.92)' : 'rgba(6,19,26,.82)';
    x.beginPath(); x.roundRect ? x.roundRect(x0, y, tw, 13, 3) : x.rect(x0, y, tw, 13); x.fill();
    x.strokeStyle = coul; x.lineWidth = fort ? 2 : 1;
    x.beginPath(); x.roundRect ? x.roundRect(x0 + .5, y + .5, tw - 1, 12, 3) : x.rect(x0 + .5, y + .5, tw - 1, 12); x.stroke();
    x.fillStyle = clair ? '#16202A' : coul; x.fillText(tx, x0 + 4, y + 7);
    x.globalAlpha = 1; x.lineWidth = 1;
  };
  const tr = trouvaille ? qzTrouve(b, t) : null;
  if (tr) boite('SSTV trouvée · ' + tr.mode, qaX(tr.hz, b, t, w), clair ? '#8A4B00' : '#FFB454', false, tr.a);
  for (const z of l.slice().reverse()) {
    const p = qzPlace(z.bas, z.haut, b, t, w); if (!p) continue;
    boite(qzTexte(z.etiquette, z.court, p[1] - p[0], mes, 150), (p[0] + p[1]) / 2, qzCouleur(z.couleur, clair), z.principal, 1);
  }
  x.textBaseline = 'alphabetic';
}
/** The SSTV search's zone: a discreet dashed line at the spectrum's top, its ends ticked. */
function qzFouille(x, w, b, t, y, clair) {
  const f = qzFrais() && QZ.d.fouille; if (!f) return;
  const p = qzPlace(f.bas, f.haut, b, t, w); if (!p) return;
  x.globalAlpha = .6; x.strokeStyle = clair ? '#8A4B00' : '#FFB454'; x.lineWidth = 1.5;
  x.setLineDash([6, 3]); x.beginPath(); x.moveTo(p[0], y + 1); x.lineTo(p[1], y + 1); x.stroke(); x.setLineDash([]);
  x.beginPath(); x.moveTo(p[0] + .5, y); x.lineTo(p[0] + .5, y + 5); x.moveTo(p[1] - .5, y); x.lineTo(p[1] - .5, y + 5); x.stroke();
  x.globalAlpha = 1; x.lineWidth = 1;
}
/** The search's last find in view: where, its mode, its opacity (fading towards two minutes); null when none. */
function qzTrouve(b, t) {
  const d = qzFrais() && QZ.d.trouvaille; if (!d || d.hz < b || d.hz > t) return null;
  const a = qzFondu(d.ageS + (performance.now() - QZ.recu) / 1000, QZ.d.dureeTrouvailleS || 120);
  return a > 0 ? { hz: d.hz, mode: d.mode, a: a, ageS: Math.round(d.ageS + (performance.now() - QZ.recu) / 1000) } : null;
}
/** Its mark: a triangle at the top and a dotted line down. */
function qzTrouvaille(x, w, b, t, y0, h, clair) {
  const tr = qzTrouve(b, t); if (!tr) return;
  const px = Math.round(qaX(tr.hz, b, t, w)) + .5, c = clair ? '#8A4B00' : '#FFB454';
  x.globalAlpha = tr.a; x.strokeStyle = c; x.fillStyle = c;
  x.setLineDash([1, 3]); x.beginPath(); x.moveTo(px, y0 + 8); x.lineTo(px, y0 + h); x.stroke(); x.setLineDash([]);
  x.beginPath(); x.moveTo(px, y0 + 9); x.lineTo(px - 5, y0 + 1); x.lineTo(px + 5, y0 + 1); x.closePath(); x.fill();
  x.strokeStyle = clair ? '#FFFFFF' : '#06131A'; x.stroke();
  x.globalAlpha = 1;
}
/** The bubble's part for the zone under [px] (and the find near it), '' when none. */
function qzBulle(px, w, b, t) {
  let h = '';
  const z = qzA(qzZones(), px, b, t, w);
  if (z) {
    const m = qzMots(z);
    h = '<span style="color:' + qzCouleur(z.couleur, qaClair()) + '">■</span> <b>' + esc(m[0]) + '</b> · ' + qFmt(Math.round(z.cadran)) + (m.length > 1 ? ' · ' + esc(m.slice(1).join(' · ')) : '') +
      (z.type === 'canal' ? '<br><span class="petit">clic : écouter ce canal (décodeur principal, réception seule)</span>' : '');
  }
  const tr = qzTrouve(b, t);
  if (tr && Math.abs(qaX(tr.hz, b, t, w) - px) <= 6) h += (h ? '<br>' : '') + 'Recherche SSTV : <b>' + esc(tr.mode) + '</b> trouvée ici il y a ' + tr.ageS + ' s';
  return h;
}
/** A click on an SSTV channel's band: as « Écouter ce canal ». True when it was one. */
function qzClic(px, w, b, t) {
  const z = qzA(qzZones(), px, b, t, w);
  if (!z || z.type !== 'canal' || typeof csvEcoute !== 'function') return false;
  csvEcoute(z.id);
  return true;
}
function qzCanalA(px, w, b, t) { const z = qzA(qzZones(), px, b, t, w); return !!z && z.type === 'canal'; }
setInterval(qzTic, 1000);
// A picture under way: a few frames a second while its band breathes (the lines redraw it anyway when they come fast).
setInterval(() => { if (QZ.enCours && qzFrais() && !document.hidden && !g('v-qo100').hidden) qaPlanifie(); }, 120);

// ---- gestures on the spectrum: the same as on the waterfall
/** A click at sky [hz]: a recognised signal near it is tuned in its mode (SSTV centred in the audio), else the point, the sideband taken into account. */
function qaAccordeA(hz, hzParPx) {
  const tol = Math.max(600, hzParPx * 8), k = tqCorr();
  const s = tqNommes().filter(q => Math.abs(q.hz + k - hz) <= q.largeurHz / 2 + tol).sort((p, q) => Math.abs(p.hz + k - hz) - Math.abs(q.hz + k - hz))[0];
  if (s) tqAccorde(s);
  else tqPost('api/qo100/accorde?clic=1&hz=' + Math.round(hz)).then(() => chargeQo100());
}
document.addEventListener('DOMContentLoaded', function () {
  const c = g('o-spectre'); if (!c) return;
  const hzDe = ev => { const fz = tqFenetre(), bb = c.getBoundingClientRect(); return { fz: fz, bb: bb, hz: qaHz(ev.clientX - bb.left, fz.b, fz.t, bb.width) }; };
  let gl = null, saute = false;
  c.addEventListener('mousemove', ev => {
    if (!OP || gl && gl.bouge) return;
    const p = hzDe(ev), e = g('o-pano-bulle'), py = ev.clientY - p.bb.top;
    const q = qaBoiteA(ev.clientX - p.bb.left, py) || qaSignalA(p.hz, (p.fz.t - p.fz.b) / Math.max(1, p.bb.width - 8));
    c.style.cursor = qaBoiteA(ev.clientX - p.bb.left, py) || qzCanalA(ev.clientX - p.bb.left, p.bb.width, p.fz.b, p.fz.t) ? 'pointer' : 'crosshair';
    const zb = qzBulle(ev.clientX - p.bb.left, p.bb.width, p.fz.b, p.fz.t);
    const t = (zb ? zb + '<hr style="margin:3px 0;border:0;border-top:1px solid var(--ligne)">' : '') + (q ? qaDetail(q, p.hz) : '<b>' + qFmt(Math.round(p.hz / 10) * 10) + '</b>' + esc(qaNiveauTxt(p.hz)) + esc(qRegle(Math.round(p.hz))) + '<br><span class="petit">clic : accorder · molette : zoom · glisser : déplacer · double-clic : vue entière</span>');
    if (e.dataset.vu !== t) { e.dataset.vu = t; e.innerHTML = t; }
    e.hidden = false; e.style.left = Math.min(innerWidth - e.offsetWidth - 6, ev.clientX + 14) + 'px'; e.style.top = Math.max(4, ev.clientY - e.offsetHeight - 10) + 'px';
    QA.cur = ev.clientX - p.bb.left; oCur = { x: QA.cur }; dessinePano();
  });
  c.addEventListener('mouseleave', () => { QA.cur = null; oCur = null; g('o-pano-bulle').hidden = true; dessinePano(); });
  c.addEventListener('wheel', ev => { ev.preventDefault(); if (!OP) return;
    if (ev.shiftKey) { qPas((ev.deltaY < 0 ? 1 : -1) * 100); return; }
    tqZoomA(ev.deltaY < 0 ? 1 / 1.25 : 1.25, hzDe(ev).hz); }, { passive: false });
  c.addEventListener('pointerdown', ev => { if (!OP || ev.button !== 0) return; const fz = tqFenetre(); gl = { x: ev.clientX, b: fz.b, t: fz.t, bouge: false }; });
  c.addEventListener('pointermove', ev => {
    if (!gl) return;
    const dx = ev.clientX - gl.x; if (!gl.bouge && Math.abs(dx) < 5) return;
    if (!gl.bouge) { gl.bouge = true; c.setPointerCapture(ev.pointerId); }
    const bb = c.getBoundingClientRect(), span = gl.t - gl.b, B = OP.regletteBas, T = OP.regletteHaut;
    const b0 = Math.max(B, Math.min(T - span, Math.round(gl.b - dx * span / Math.max(1, bb.width - 8))));
    tqFen = { b: b0, t: b0 + span, z: tqZ, libre: true }; dessinePano(); dessineReglette();
  });
  c.addEventListener('pointerup', () => { if (gl && gl.bouge) { saute = true; ticPano(); } gl = null; });
  c.addEventListener('pointercancel', () => { gl = null; });
  c.addEventListener('click', ev => {
    if (!OP) return; if (saute) { saute = false; return; }
    const p = hzDe(ev), lb = qaBoiteA(ev.clientX - p.bb.left, ev.clientY - p.bb.top);
    if (lb) { if (lb.decode) tqDecode(lb.s); else tqAccorde(lb.s); return; }
    if (qzClic(ev.clientX - p.bb.left, p.bb.width, p.fz.b, p.fz.t)) return;
    qaAccordeA(p.hz, (p.fz.t - p.fz.b) / Math.max(1, p.bb.width - 8));
  });
  c.addEventListener('dblclick', ev => { ev.preventDefault(); tqZ = OP.regletteHaut - OP.regletteBas; tqFen = null; try { g('tq-zoom').value = String(tqZ); } catch (x) {} dessineQo100(); ticPano(); });
  window.addEventListener('resize', () => { QA.chuteCle = ''; qaEnvoieVue(); });
  setInterval(() => { qaConnecte(); qaEnvoieVue(); }, 500);
  document.addEventListener('visibilitychange', qaConnecte);
  qzTic();
  qaReglagesRend();
});
"""

    /** The style and the script, set at the end of the QO-100 view (the script with its identifier, as the cockpit's). */
    const val BLOC = "<style>$STYLE</style><script id=\"qa-analyseur\">$SCRIPT</script>"
}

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
 * The audio waterfall (frequency / time of the sound a decoder hears), one component for every mode and for TellusMe:
 * no dependency on [PagePc] (no `g()`, no `E`, no `S`), only the DOM, `fetch` for reading and a text function passed in.
 *
 * **Where the rows come from.** The server (`GET api/son/chute?source=carte|sdr&depuis=N`, [fr.f4ioz.satcombo.audio.ChuteAudio]:
 * one FFT of the sound already decoded, ten rows a second at most) or, with no server, [caAnalyse] (the same FFT in the page,
 * fed with the samples of a Web Audio node). One poller for all the waterfalls of the page, only while one is visible and
 * the tab is shown: no second sound stream, no second decoding.
 *
 * **What it draws.** The rows scroll down, drawn at the canvas's real size (device pixels, the bins interpolated: no CSS stretch),
 * a high-contrast scale (black, night blue, blue, cyan, yellow, red, white) set on the noise floor (a low percentile) over
 * 25..45 dB, two sliders kept in localStorage (« Contraste », « Plancher »), the axis in Hz, the marks of the mode
 * ([caRepere]: CW tone, FT8 200–3000 Hz, APRS 1200/2200 Hz, SSTV 1100–2300 Hz…) and the operator's cursor: a click only puts
 * a mark (a line and its Hz). It never tunes the rig, never answers, never transmits: the only network call is the GET above.
 *
 * - [CODE]: pure functions (tested by node in ChuteAudioJsTest): `caDecode`, `caPalette`, `caEchelle`, `caCouleur`, `caRepere`,
 *   `caTicks`, `caColonne`, `caLigneRgba`, `caAnalyse`,
 *   `caDynamique`, `caPercentile`, `caPlancher`, `caCarte`, `caLignePixels`.
 * - [PAGE]: the DOM side: `caMonte(element, options)`, `caAuto(racine)` (every `.ca-slot[data-ca-mode]`), the shared poller.
 * - [STYLE]: the look (tokens of the page: `--s0`, `--ligne`, `--texte-2`, `--rx`, `--mark`).
 *
 * Use in TellusMe: include CODE + PAGE + STYLE, give `caMonte(el, { mode: 'cw', ton: () => 700, source: () => 'carte', url: 'api/son/chute',
 * texte: (cle, fr) => fr })`, or without a server `const a = caAnalyse(); inst.pousseLigne(a.pousse(float32, rate))`.
 * Plain constants: no Kotlin template in here, and the JS uses no template literals.
 */
object ChuteAudioJs {

    const val CODE = """
// ---- ChuteAudioJs.CODE (pure) ----
var CA_DB_BAS = -110, CA_DB_HAUT = -10;
/** A server row (base 64) as bytes. */
function caDecode(b64) {
  var s = (typeof atob === 'function') ? atob(b64) : Buffer.from(b64, 'base64').toString('binary');
  var o = new Uint8Array(s.length);
  for (var i = 0; i < s.length; i++) o[i] = s.charCodeAt(i);
  return o;
}
/**
 * The colour stops of the scale, a modern receiver's: black (the noise), night blue, blue, cyan, yellow, red, white (the strongest).
 * Wide steps of hue, so that a few dB read as a change of colour and not as a dull shade of the same one.
 */
var CA_ARRETS = [[0, [0, 0, 0]], [0.14, [8, 14, 60]], [0.32, [18, 64, 220]], [0.5, [0, 214, 240]], [0.68, [255, 232, 30]], [0.86, [240, 36, 24]], [1, [255, 255, 255]]];
/** The 256 colours of the scale (stops [arrets], default [CA_ARRETS]), straight lines between the stops. */
function caPalette(arrets) {
  var A = arrets || CA_ARRETS, p = [];
  for (var i = 0; i < 256; i++) {
    var x = i / 255, k = 1;
    while (k < A.length - 1 && x > A[k][0]) k++;
    var a = A[k - 1], b = A[k], f = (x - a[0]) / (b[0] - a[0] || 1);
    p.push([0, 1, 2].map(function (c) { return Math.round(a[1][c] + (b[1][c] - a[1][c]) * f); }));
  }
  return p;
}
var CA_PAL = caPalette();
/** dB per unit of the 0..1 byte range (the byte spans -110..-10 dBFS: 100 dB). */
var CA_DB_SPAN = CA_DB_HAUT - CA_DB_BAS;
/** The dynamic range (dB) from black to white for [contraste] 0..1: 45 dB (soft) .. 25 dB (hard), 35 dB in the middle. */
function caDynamique(contraste) { var c = contraste == null ? 0.5 : Math.max(0, Math.min(1, contraste)); return 45 - 20 * c; }
/**
 * The scale: [bas] and [haut] in 0..1 of the byte range (the byte is 0 at -110 dBFS, 255 at -10 dBFS).
 * Automatic: black sits at the estimated noise floor [plancher] (0..1) moved by [decalage] dB (the « Plancher » slider, -10..+20,
 * +4 by default: the noise stays dark), white [caDynamique] dB higher. [contraste] 0..1 sets that range.
 */
function caEchelle(o) {
  o = o || {};
  var dyn = caDynamique(o.contraste) / CA_DB_SPAN;
  var dec = (o.decalage == null ? 4 : Math.max(-10, Math.min(20, o.decalage))) / CA_DB_SPAN;
  var bas = o.auto === false ? (o.bas == null ? 0.15 : o.bas) : Math.max(0, Math.min(0.85, (o.plancher == null ? 0.2 : o.plancher) + dec));
  return { bas: bas, haut: bas + dyn };
}
/** The value (byte) at fraction [p] (0..1) of the sorted bins [i0]..[i1] of a row. */
function caPercentile(ligne, p, i0, i1) {
  var a = i0 == null ? 0 : Math.max(0, i0), b = i1 == null ? ligne.length - 1 : Math.min(ligne.length - 1, i1);
  if (b < a) return 0;
  var c = Array.prototype.slice.call(ligne, a, b + 1).sort(function (x, y) { return x - y; });
  return c[Math.max(0, Math.min(c.length - 1, Math.floor(p * (c.length - 1))))];
}
/**
 * The noise floor of a row (0..1): its 20th percentile, over the bins [i0]..[i1] shown (the silent band above the receiver's
 * filter would pull it down otherwise). [prec] the previous estimate: it falls fast (a fade) and rises slowly (a picture
 * filling the band must not light the noise up).
 */
function caPlancher(ligne, prec, i0, i1) {
  if (!ligne || !ligne.length) return prec == null ? 0.2 : prec;
  var v = caPercentile(ligne, 0.2, i0, i1) / 255;
  if (prec == null) return v;
  return prec + (v - prec) * (v < prec ? 0.25 : 0.04);
}
/** A byte's colour [r,g,b] on [ech]. */
function caCouleur(v, ech) {
  var x = (v / 255 - ech.bas) / (ech.haut - ech.bas);
  return CA_PAL[Math.max(0, Math.min(255, Math.round(x * 255)))];
}
/** A row as RGBA pixels, bins [i0]..[i1] (inclusive), one pixel a bin. */
function caLigneRgba(ligne, i0, i1, ech) {
  var n = i1 - i0 + 1, o = new Uint8ClampedArray(n * 4);
  for (var k = 0; k < n; k++) {
    var c = caCouleur(ligne[i0 + k] || 0, ech);
    o[4 * k] = c[0]; o[4 * k + 1] = c[1]; o[4 * k + 2] = c[2]; o[4 * k + 3] = 255;
  }
  return o;
}
/**
 * Where each of the [larg] pixels of the canvas falls in a row of [pas] Hz a bin, for the view [bas]..[haut] Hz: the bin
 * (fractional) under the pixel's centre. The canvas is drawn at its real size (device pixels), never stretched by the CSS.
 */
function caCarte(larg, bas, haut, pas) {
  var c = new Float32Array(Math.max(1, larg));
  for (var x = 0; x < c.length; x++) c[x] = (bas + (x + 0.5) / c.length * (haut - bas)) / pas;
  return c;
}
/** A row as [carte].length RGBA pixels: the bytes between two bins linearly interpolated, then coloured on [ech]. */
function caLignePixels(ligne, carte, ech) {
  var n = carte.length, o = new Uint8ClampedArray(n * 4), last = ligne.length - 1;
  for (var x = 0; x < n; x++) {
    var f = Math.max(0, Math.min(last, carte[x])), k = Math.floor(f), t = f - k;
    var v = k >= last ? ligne[last] : ligne[k] + (ligne[k + 1] - ligne[k]) * t;
    var c = caCouleur(v || 0, ech);
    o[4 * x] = c[0]; o[4 * x + 1] = c[1]; o[4 * x + 2] = c[2]; o[4 * x + 3] = 255;
  }
  return o;
}
/** The bin of a frequency (a row of [pas] Hz a byte). */
function caColonne(hz, pas) { return Math.round(hz / pas); }
/** The default window of the view for a mode: [bas, haut] in Hz. */
function caPortee(mode, o) {
  o = o || {};
  if (o.bas != null && o.haut != null) return [o.bas, o.haut];
  if (mode === 'cw') return [0, 2000];
  if (mode === 'ft8' || mode === 'ft4') return [0, 3200];
  return [0, 3000];
}
/**
 * The marks of a mode, to draw over the waterfall: { hz, hz2?, texte, genre: 'ligne' | 'bande' }.
 * CW: the tone (and a band of +-100 Hz); FT8/FT4: the 200..3000 Hz window; APRS: the 1200 and 2200 Hz tones;
 * SSTV: 1200 (sync, a plain line), 1500 (black) and 2300 (white) dashed (`tirets`), the picture band 1500..2300; telemetry: the packet tones.
 */
function caRepere(mode, o) {
  o = o || {};
  var m = [];
  if (mode === 'cw') { var t = o.ton || 700; m.push({ hz: t - 100, hz2: t + 100, texte: '', genre: 'bande' }, { hz: t, texte: t + ' Hz', genre: 'ligne' }); }
  else if (mode === 'ft8' || mode === 'ft4') m.push({ hz: 200, hz2: 3000, texte: (mode === 'ft4' ? 'FT4' : 'FT8') + ' 200-3000', genre: 'bande' });
  else if (mode === 'aprs') m.push({ hz: 1200, texte: '1200', genre: 'ligne' }, { hz: 2200, texte: '2200', genre: 'ligne' });
  else if (mode === 'sstv') m.push({ hz: 1500, hz2: 2300, texte: '', genre: 'bande' }, { hz: 1200, texte: '1200', genre: 'ligne' }, { hz: 1500, texte: '1500', genre: 'ligne', tirets: true }, { hz: 2300, texte: '2300', genre: 'ligne', tirets: true });
  else if (mode === 'tlm') m.push({ hz: 1200, texte: '1200', genre: 'ligne' }, { hz: 2200, texte: '2200', genre: 'ligne' });
  return m;
}
/** The graduations of the axis between [bas] and [haut] Hz: about [n] of them, round numbers. */
function caTicks(bas, haut, n) {
  var etendue = haut - bas, brut = etendue / Math.max(1, n || 6);
  var pas = [50, 100, 200, 250, 500, 1000, 2000].filter(function (p) { return p >= brut; })[0] || 2000;
  var t = [];
  for (var f = Math.ceil(bas / pas) * pas; f <= haut + 0.001; f += pas) t.push({ hz: f, texte: f >= 1000 ? (f / 1000).toString().replace('.', ',') + 'k' : String(f) });
  return t;
}
/** The pixel (0..larg) of a frequency in the view, or -1 outside. */
function caX(hz, bas, haut, larg) { return hz < bas || hz > haut ? -1 : (hz - bas) / (haut - bas) * larg; }
/** The frequency under a pixel. */
function caHz(x, bas, haut, larg) { return bas + Math.max(0, Math.min(1, x / larg)) * (haut - bas); }
/**
 * The same rows as the server's, made in the page from samples (no server: TellusMe, a Web Audio node).
 * { pousse(float32, rate) -> rows (Uint8Array) , pas } ; one row each [cadenceMs], an FFT of about 20 Hz a bin, to [maxHz].
 */
function caAnalyse(o) {
  o = o || {};
  var maxHz = o.maxHz || 4000, cad = o.cadenceMs || 100;
  var rate = 0, N = 0, fen = null, re = null, im = null, bins = 0, buf = null, ecrit = 0, prochain = 0;
  function prepare(fs) {
    rate = fs; N = 512; while (N < fs / 24) N *= 2; if (N > 4096) N = 4096;
    fen = new Float64Array(N); for (var i = 0; i < N; i++) fen[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / (N - 1));
    re = new Float64Array(N); im = new Float64Array(N); bins = Math.max(8, Math.min(N / 2, Math.floor(maxHz * N / fs)));
    buf = new Float32Array(N * 4); ecrit = 0; prochain = 0;
  }
  function fft() {
    var n = N, j = 0, i, t;
    for (i = 1; i < n; i++) {
      var bit = n >> 1;
      for (; j & bit; bit >>= 1) j ^= bit;
      j ^= bit;
      if (i < j) { t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
    }
    for (var len = 2; len <= n; len <<= 1) {
      var ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
      for (i = 0; i < n; i += len) {
        var cr = 1, ci = 0;
        for (var k = 0; k < len / 2; k++) {
          var a = i + k, b = a + len / 2, xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
          re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi;
          var nr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = nr;
        }
      }
    }
  }
  return {
    pas: function () { return rate ? rate / N : 0; },
    pousse: function (pcm, fs) {
      if (!pcm || !pcm.length || fs < 4000) return [];
      if (fs !== rate) prepare(fs);
      var out = [], i, pas = Math.max(1, Math.round(fs * cad / 1000));
      for (i = 0; i < pcm.length; i++) buf[(ecrit + i) % buf.length] = pcm[i];
      ecrit += pcm.length;
      if (ecrit - prochain > pas * 4) prochain = ecrit - pas;
      while (ecrit >= prochain + N) {
        var fin = prochain + N;
        for (i = 0; i < N; i++) { re[i] = buf[(fin - N + i) % buf.length] * fen[i]; im[i] = 0; }
        fft();
        var row = new Uint8Array(bins);
        for (var k = 0; k < bins; k++) {
          var db = 20 * Math.log(Math.max(Math.sqrt(re[k] * re[k] + im[k] * im[k]) / (N / 4), 1e-9)) / Math.LN10;
          row[k] = Math.max(0, Math.min(255, Math.floor((db - CA_DB_BAS) / (CA_DB_HAUT - CA_DB_BAS) * 255)));
        }
        out.push(row); prochain += pas;
      }
      return out;
    }
  };
}
"""

    const val PAGE = """
// ---- ChuteAudioJs.PAGE (the DOM; one poller for every waterfall) ----
var CA = { inst: [], depuis: {}, minuterie: null, etat: 'attente', pas: 0, haut: 4000, delai: 250, memo: {} };
function caActif() { try { return localStorage.getItem('satme.chute') !== 'off'; } catch (x) { return true; } }
function caRegle(on) {
  try { localStorage.setItem('satme.chute', on ? 'on' : 'off'); } catch (x) {}
  var c = document.getElementById('ap-chute'); if (c) c.checked = on;
  CA.inst.forEach(function (i) { i.rafraichit(); });
  caPlanifie(0);
}
function caVu(i) { return !!(i.el && i.el.isConnected && i.el.offsetParent !== null && i.el.getClientRects().length); }
function caVisible(i) { return !i.externe && caVu(i); }
function caPlanifie(ms) {
  if (CA.minuterie) clearTimeout(CA.minuterie);
  CA.minuterie = setTimeout(caTic, ms);
}
async function caTic() {
  CA.minuterie = null;
  var vus = CA.inst.filter(function (i) { return caVisible(i); });
  if (document.hidden || !caActif() || !vus.length) { caPlanifie(1000); return; }
  vus.forEach(function (i) { i.textes(); });
  var src = vus[0].source(), url = vus[0].url;
  try {
    var r = await fetch(url + '?source=' + encodeURIComponent(src) + '&depuis=' + (CA.depuis[src] || 0), { cache: 'no-store' });
    var j = r.ok ? await r.json() : null;
    if (!j || j.ok === false) { CA.etat = 'indispo'; vus.forEach(function (i) { i.etat('indispo'); }); caPlanifie(5000); return; }
    if (j.seq < (CA.depuis[src] || 0)) CA.depuis[src] = 0;
    CA.pas = j.pas; CA.haut = j.haut; CA.etat = j.actif ? 'ok' : 'silence';
    (j.lignes || []).forEach(function (l) {
      CA.depuis[src] = Math.max(CA.depuis[src] || 0, l.s);
      var d = caDecode(l.d);
      vus.forEach(function (i) { i.pousseLigne(d, j.pas); });
    });
    vus.forEach(function (i) { i.etat(j.actif ? 'ok' : 'silence'); });
    caPlanifie(j.actif ? CA.delai : 1000);
  } catch (x) { vus.forEach(function (i) { i.etat('indispo'); }); caPlanifie(5000); }
}
/**
 * Puts a waterfall in [el]. Options: mode ('sstv' 'ft8' 'ft4' 'aprs' 'cw' 'tlm'), source() -> 'carte' | 'sdr', url (default 'api/son/chute'),
 * ton() -> Hz (CW), texte(cle, fr) -> the words, hauteur (px, default 76) or hauteurCss (the zone's CSS height, the overlay follows it),
 * bas/haut (Hz), lignes (rows kept, default 80), surcouche(ctx, geo) -> called on every redraw to draw the page's own marks.
 * externe (fed by the page, not the poller), compact (no head). Returns { pousseLigne(bytes, pasHz), mode(m), marque(hz), regle(c, d), efface(), rafraichit(), detruit() }.
 */
function caMonte(el, o) {
  o = o || {};
  var T = o.texte || function (c, fr) { return fr; };
  var mode = o.mode || 'sstv';
  // [externe]: fed by the page itself (pousseLigne), never by the shared poller; [compact]: the drawing only, no head.
  var inst = { el: el, url: o.url || 'api/son/chute', source: o.source || function () { return 'carte'; }, externe: !!o.externe };
  var H = o.lignes || 80, hauteur = o.hauteur || 76, AXE = 13;
  var mem = {}; try { mem = JSON.parse(localStorage.getItem('satme.chute.reglage') || '{}') || {}; } catch (x) {}
  var contraste = mem.contraste == null ? 0.5 : mem.contraste, decalage = mem.plancher == null ? 4 : mem.plancher;
  var plancher = null, marque = null, hist = [], pas = 0, etat = 'attente', bas = 0, haut = 3000;
  // The canvases at their real size: [dpr] device pixels a CSS pixel; [W]/[Hc] the CSS size, [carte] each device column's bin.
  var dpr = 1, W = 300, Hc = hauteur, carte = null, reste = 0;
  el.classList.add('ca'); if (o.compact) el.classList.add('ca-compact');
  el.innerHTML = '<div class="ca-tete"><b class="ca-titre"></b><span class="ca-info"></span><span class="ca-esp"></span>' +
    '<label class="ca-ctl"><span class="ca-lc"></span><input type="range" min="0" max="100" class="ca-contraste"></label>' +
    '<label class="ca-ctl"><span class="ca-lp"></span><input type="range" min="-10" max="20" step="1" class="ca-plancher"></label>' +
    '<button type="button" class="ca-b ca-off"></button></div>' +
    '<div class="ca-zone"><canvas class="ca-c"></canvas><canvas class="ca-o"></canvas><div class="ca-msg" hidden></div></div>' +
    '<div class="ca-coupee" hidden><span class="ca-ct"></span> <button type="button" class="ca-b ca-on"></button></div>';
  var q = function (s) { return el.querySelector(s); };
  var cv = q('.ca-c'), ov = q('.ca-o'), zone = q('.ca-zone'), msg = q('.ca-msg'), rg = q('.ca-contraste'), rp = q('.ca-plancher');
  var cx = cv.getContext('2d'), co = ov.getContext('2d');
  inst.textes = function () {
    q('.ca-titre').textContent = T('ca_titre', 'Chute audio');
    q('.ca-lc').textContent = T('ca_contraste', 'Contraste');
    q('.ca-lp').textContent = T('ca_plancher', 'Plancher');
    rg.title = T('ca_contraste_d', 'Écart entre le noir et le blanc : à droite, le signal ressort davantage (25 dB), à gauche, plus de nuances (45 dB)');
    rp.title = T('ca_plancher_d', 'Où commence le noir, par rapport au bruit mesuré : à droite, le bruit s’assombrit ; à gauche, il se voit');
    q('.ca-off').textContent = T('ca_couper', 'Couper'); q('.ca-off').title = T('ca_couper_d', 'Couper la chute d’eau (moins de travail pour le navigateur)');
    q('.ca-ct').textContent = T('ca_coupee', 'Chute d’eau coupée.'); q('.ca-on').textContent = T('ca_remettre', 'Remettre');
    zone.title = T('ca_clic', 'Un clic pose un repère (il ne change rien d’autre) ; un double-clic l’enlève.');
  };
  inst.textes();
  zone.style.height = o.hauteurCss || (hauteur + 'px'); rg.value = Math.round(contraste * 100); rp.value = decalage;
  function portee() { var p = caPortee(mode, o); bas = p[0]; haut = Math.min(p[1], CA.haut || p[1]); if (haut <= bas) haut = bas + 1000; }
  function dims() {
    dpr = Math.max(1, Math.min(3, window.devicePixelRatio || 1));
    W = Math.max(60, zone.clientWidth || 300);
    Hc = o.hauteurCss ? Math.max(20, zone.clientHeight || hauteur) : hauteur;
    var pw = Math.round(W * dpr), ph = Math.round(Hc * dpr);
    if (ov.width !== pw || ov.height !== ph) { ov.width = pw; ov.height = ph; }
    portee();
    var neuf = cv.width !== pw || cv.height !== ph;
    if (neuf) { cv.width = pw; cv.height = ph; }
    var c = pas ? caCarte(pw, bas, haut, pas) : null;
    if (neuf || !carte || !c || c.length !== carte.length || c[0] !== carte[0] || c[c.length - 1] !== carte[carte.length - 1]) { carte = c; redessine(); }
  }
  function ech() { return caEchelle({ contraste: contraste, plancher: plancher, decalage: decalage }); }
  /** The device rows of the canvas for one history row (the rows fill the height, at least one pixel each). */
  function pixRang() { return cv.height / H; }
  function redessine() {
    cx.fillStyle = '#000'; cx.fillRect(0, 0, cv.width, cv.height);
    reste = 0;
    if (!pas || !carte || !hist.length) return;
    var pw = cv.width, ph = cv.height, img = cx.createImageData(pw, ph), d = img.data, e = ech(), r = pixRang(), cache = {};
    for (var y = 0; y < ph; y++) {
      var k = Math.floor(y / r); if (k >= hist.length) break;
      var px = cache[k] || (cache[k] = caLignePixels(hist[hist.length - 1 - k], carte, e));
      d.set(px, y * pw * 4);
    }
    try { cx.putImageData(img, 0, 0); } catch (x) {}
  }
  /** A new row on top: the picture moves down by a whole number of device pixels (the fraction carried to the next row). */
  function pousseHaut(ligne) {
    reste += pixRang();
    var k = Math.floor(reste); if (k < 1) return;
    reste -= k;
    var pw = cv.width, ph = cv.height;
    if (ph - k > 0) cx.drawImage(cv, 0, 0, pw, ph - k, 0, k, pw, ph - k);
    var px = caLignePixels(ligne, carte, ech()), img = cx.createImageData(pw, k);
    for (var y = 0; y < k; y++) img.data.set(px, y * pw * 4);
    try { cx.putImageData(img, 0, 0); } catch (x) {}
  }
  /** A vertical line at [x] CSS px, crisp: plain or dashed ([tirets]). */
  function trait(x, y0, y1, couleur, tirets) {
    co.save(); co.strokeStyle = couleur; co.lineWidth = 1; co.setLineDash(tirets ? [4, 3] : []);
    co.beginPath(); co.moveTo(Math.round(x) + 0.5, y0); co.lineTo(Math.round(x) + 0.5, y1); co.stroke(); co.restore();
  }
  function etiquette(texte, x, y, couleur) {
    var w = co.measureText(texte).width, tx = Math.max(1, Math.min(W - w - 3, x));
    co.fillStyle = 'rgba(0,0,0,.72)'; co.fillRect(tx - 2, y - 10, w + 4, 13); co.fillStyle = couleur; co.fillText(texte, tx, y);
  }
  function reperes() {
    var Hh = Hc, hb = Hh - AXE;
    co.setTransform(dpr, 0, 0, dpr, 0, 0);
    co.clearRect(0, 0, W, Hh);
    co.font = '10px sans-serif';
    caRepere(mode, { ton: o.ton ? o.ton() : 0 }).forEach(function (m) {
      var x = caX(m.hz, bas, haut, W);
      if (m.genre === 'bande') {
        var x2 = caX(Math.min(m.hz2, haut), bas, haut, W), x1 = Math.max(0, x < 0 ? 0 : x);
        // A very light tint (the waterfall stays readable under it) and a stronger strip along the top.
        if (x2 > x1) { co.fillStyle = 'rgba(176,124,255,.06)'; co.fillRect(x1, 0, x2 - x1, hb); co.fillStyle = 'rgba(176,124,255,.8)'; co.fillRect(x1, 0, x2 - x1, 2); }
        if (m.texte && x2 > x1) etiquette(m.texte, x1 + 4, 12, '#E2D2FF');
      } else if (x >= 0) {
        trait(x, 0, hb, m.tirets ? 'rgba(255,255,255,.8)' : 'rgba(255,209,102,.95)', m.tirets);
        if (m.texte) etiquette(m.texte, Math.round(x) + 3, 12, m.tirets ? '#FFFFFF' : '#FFD166');
      }
    });
    // A page's own marks over the waterfall (the SSTV tuning aid): given the geometry (CSS pixels), it draws on [co] itself.
    if (o.surcouche) { try { co.save(); o.surcouche(co, { W: W, H: Hh, axe: AXE, bas: bas, haut: haut, x: function (hz) { return caX(hz, bas, haut, W); }, el: el, trait: trait }); } catch (x) {} co.restore(); }
    if (marque != null) {
      var xm = caX(marque, bas, haut, W);
      if (xm >= 0) { trait(xm, 0, hb, '#3FE0C8', false); co.font = 'bold 11px sans-serif'; etiquette(Math.round(marque) + ' Hz', Math.round(xm) + 4, hb - 4, '#3FE0C8'); }
    }
    // The axis: its own dark strip, light ink whatever the page's theme (the waterfall is dark in both).
    co.fillStyle = 'rgba(0,0,0,.85)'; co.fillRect(0, hb, W, AXE);
    co.fillStyle = '#C9D4DE'; co.font = '10px sans-serif';
    caTicks(bas, haut, Math.max(3, Math.floor(W / 70))).forEach(function (t) {
      var x = caX(t.hz, bas, haut, W); co.fillRect(Math.round(x), hb, 1, 3);
      co.fillText(t.texte, Math.min(W - 18, Math.max(0, x - 6)), Hh - 2);
    });
  }
  function dit(texte) { msg.hidden = !texte; msg.textContent = texte || ''; }
  inst.etat = function (e) {
    etat = e;
    dit(e === 'silence' ? T('ca_pas_de_son', 'Pas de son sur cette entrée') : e === 'indispo' ? T('ca_indispo', 'Chute d’eau indisponible') : '');
    q('.ca-info').textContent = pas ? Math.round(pas) + ' Hz / ' + T('ca_colonne', 'colonne') : '';
  };
  inst.pousseLigne = function (ligne, pasHz) {
    if (!ligne) return;
    if (pasHz && Math.abs(pasHz - pas) > 0.01) { pas = pasHz; dims(); }
    plancher = caPlancher(ligne, plancher, pas ? Math.floor(bas / pas) : null, pas ? Math.ceil(haut / pas) : null);
    hist.push(ligne); if (hist.length > H) hist.shift();
    if (!pas || !carte) return;
    pousseHaut(ligne);
    reperes();
  };
  inst.mode = function (m) { if (m && m !== mode) { mode = m; dims(); redessine(); reperes(); } return mode; };
  inst.marque = function (hz) { marque = hz == null ? null : hz; reperes(); return marque; };
  inst.reperes = function () { if (pas) reperes(); };
  /** The scale's two settings from elsewhere (another waterfall, the page's own sliders): the same for all. */
  inst.regle = function (c, d) {
    if (c === contraste && d === decalage) return;
    contraste = c; decalage = d; rg.value = Math.round(c * 100); rp.value = d; redessine();
  };
  inst.efface = function () { hist = []; plancher = null; redessine(); };
  inst.rafraichit = function () {
    var on = caActif(); q('.ca-tete').hidden = false; zone.hidden = !on; q('.ca-coupee').hidden = on;
    el.querySelectorAll('.ca-ctl').forEach(function (c) { c.hidden = !on; }); q('.ca-off').hidden = !on;
    if (on) { dims(); redessine(); reperes(); }
  };
  inst.detruit = function () { CA.inst = CA.inst.filter(function (i) { return i !== inst; }); el.innerHTML = ''; el.classList.remove('ca'); };
  // A click puts a mark (a cursor) and nothing else; a double click takes it off. The page around may listen for « ca-clic » (the pitch).
  zone.addEventListener('click', function (ev) {
    var b = ov.getBoundingClientRect();
    var hz = inst.marque(Math.round(caHz((ev.clientX - b.left) / b.width * W, bas, haut, W) / 5) * 5);
    try { el.dispatchEvent(new CustomEvent('ca-clic', { bubbles: true, detail: { hz: hz, mode: mode } })); } catch (x) {}
  });
  zone.addEventListener('dblclick', function () { inst.marque(null); });
  // The two sliders, kept in this browser for every waterfall: the range (contraste 0..1) and where black starts (plancher, dB over the noise).
  rg.addEventListener('input', function () { caRegleTous(rg.value / 100, decalage); });
  rp.addEventListener('input', function () { caRegleTous(contraste, Number(rp.value)); });
  q('.ca-off').addEventListener('click', function () { caRegle(false); });
  q('.ca-on').addEventListener('click', function () { caRegle(true); });
  if (window.ResizeObserver) new ResizeObserver(function () { if (caVu(inst)) { dims(); reperes(); } }).observe(zone);
  CA.inst.push(inst);
  inst.rafraichit(); inst.etat('attente');
  if (!CA.minuterie) caPlanifie(200);
  return inst;
}
/** The scale's settings ([c] contraste 0..1, [d] plancher dB): kept in this browser and given to every waterfall of the page at once. */
function caRegleTous(c, d) {
  try { localStorage.setItem('satme.chute.reglage', JSON.stringify({ contraste: c, plancher: d })); } catch (x) {}
  CA.inst.forEach(function (i) { if (i.regle) i.regle(c, d); });
}
/** The settings kept: { contraste 0..1, plancher dB }. */
function caReglage() {
  var m = {}; try { m = JSON.parse(localStorage.getItem('satme.chute.reglage') || '{}') || {}; } catch (x) {}
  return { contraste: m.contraste == null ? 0.5 : m.contraste, plancher: m.plancher == null ? 4 : m.plancher };
}
/** Every <div class="ca-slot" data-ca-mode="sstv"> under [racine] gets its waterfall; the source is [source] (a function), once. */
function caAuto(racine, o) {
  o = o || {};
  (racine || document).querySelectorAll('.ca-slot[data-ca-mode]').forEach(function (e) {
    if (e.dataset.caFait) return; e.dataset.caFait = '1';
    var oo = {}; for (var k in o) oo[k] = o[k];
    oo.mode = e.dataset.caMode;
    e.__ca = caMonte(e, oo);
  });
}
"""

    const val STYLE = """
  /* ---------------------------------------------------------------- the audio waterfall (ChuteAudioJs) */
  .ca { display:flex; flex-direction:column; gap:3px; flex:none; margin:0 0 6px; min-width:0; }
  .ca-tete { display:flex; align-items:center; gap:8px; font-size:11px; color:var(--texte-2); min-height:18px; }
  .ca-titre { font-weight:700; letter-spacing:.3px; text-transform:uppercase; font-size:10.5px; color:var(--texte-2); }
  .ca-info { color:var(--texte-3); font-variant-numeric:tabular-nums; }
  .ca-esp { flex:1; }
  .ca-ctl { display:inline-flex; align-items:center; gap:5px; margin:0; }
  .ca-ctl input { width:56px; margin:0; padding:0; height:12px; }
  .ca-b { font-size:11px !important; padding:1px 8px !important; border-radius:var(--r1); }
  .ca-zone { position:relative; border-radius:var(--r2); overflow:hidden; background:#000; border:1px solid var(--ligne); cursor:crosshair; }
  .ca-zone canvas { position:absolute; inset:0; width:100%; height:100%; display:block; }
  .ca-c { image-rendering:auto; }
  .ca-msg { position:absolute; inset:0; display:grid; place-items:center; color:#C9D4DE; font-size:12px; background:rgba(0,0,0,.55); pointer-events:none; }
  .ca-compact > .ca-tete { display:none; }
  .ca-coupee { font-size:12px; color:var(--texte-3); display:flex; align-items:center; gap:8px; }
  @media (max-width:700px) { .ca-ctl, .ca-info { display:none; } }
"""
}

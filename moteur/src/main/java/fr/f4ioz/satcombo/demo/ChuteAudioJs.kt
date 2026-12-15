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
 * **What it draws.** The rows scroll down, a sober scale (automatic floor, a contrast slider), the axis in Hz, the marks of the mode
 * ([caRepere]: CW tone, FT8 200–3000 Hz, APRS 1200/2200 Hz, SSTV 1100–2300 Hz…) and the operator's cursor: a click only puts
 * a mark (a line and its Hz). It never tunes the rig, never answers, never transmits: the only network call is the GET above.
 *
 * - [CODE]: pure functions (tested by node in ChuteAudioJsTest): `caDecode`, `caPalette`, `caEchelle`, `caCouleur`, `caRepere`,
 *   `caTicks`, `caColonne`, `caLigneRgba`, `caAnalyse`.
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
var CA_ARRETS = [[0, [5, 10, 18]], [0.22, [12, 34, 70]], [0.45, [24, 104, 132]], [0.68, [110, 190, 150]], [0.88, [242, 222, 140]], [1, [255, 255, 255]]];
/** The 256 colours of the scale: night blue, teal, sand, white. */
function caPalette() {
  var p = [];
  for (var i = 0; i < 256; i++) {
    var x = i / 255, k = 1;
    while (k < CA_ARRETS.length - 1 && x > CA_ARRETS[k][0]) k++;
    var a = CA_ARRETS[k - 1], b = CA_ARRETS[k], f = (x - a[0]) / (b[0] - a[0] || 1);
    p.push([0, 1, 2].map(function (c) { return Math.round(a[1][c] + (b[1][c] - a[1][c]) * f); }));
  }
  return p;
}
var CA_PAL = caPalette();
/**
 * The scale: [bas] and [haut] in 0..1 of the byte range (the byte is 0 at -110 dBFS, 255 at -10 dBFS).
 * Automatic: the floor follows the quiet part of the sound (its lower quarter, smoothed), [contraste] 0..1 sets the span.
 */
function caEchelle(o) {
  o = o || {};
  var c = o.contraste == null ? 0.5 : Math.max(0, Math.min(1, o.contraste));
  var span = 0.62 - 0.4 * c;
  var bas = o.auto === false ? (o.bas == null ? 0.15 : o.bas) : Math.max(0, Math.min(0.8, (o.plancher == null ? 0.2 : o.plancher) + 0.03));
  return { bas: bas, haut: Math.min(1.2, bas + span) };
}
/** The quiet level of a row (0..1): its lower quarter's mean; [prec] the previous estimate (slow follow). */
function caPlancher(ligne, prec) {
  if (!ligne || !ligne.length) return prec == null ? 0.2 : prec;
  var c = Array.prototype.slice.call(ligne).sort(function (a, b) { return a - b; });
  var n = Math.max(1, Math.floor(c.length / 4)), s = 0;
  for (var i = 0; i < n; i++) s += c[i];
  var v = s / n / 255;
  return prec == null ? v : prec + (v - prec) * 0.1;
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
 * SSTV: 1200 (sync), 1500 (black), 2300 (white) and the band 1100..2300; telemetry: the packet tones.
 */
function caRepere(mode, o) {
  o = o || {};
  var m = [];
  if (mode === 'cw') { var t = o.ton || 700; m.push({ hz: t - 100, hz2: t + 100, texte: '', genre: 'bande' }, { hz: t, texte: t + ' Hz', genre: 'ligne' }); }
  else if (mode === 'ft8' || mode === 'ft4') m.push({ hz: 200, hz2: 3000, texte: (mode === 'ft4' ? 'FT4' : 'FT8') + ' 200-3000', genre: 'bande' });
  else if (mode === 'aprs') m.push({ hz: 1200, texte: '1200', genre: 'ligne' }, { hz: 2200, texte: '2200', genre: 'ligne' });
  else if (mode === 'sstv') m.push({ hz: 1100, hz2: 2300, texte: '', genre: 'bande' }, { hz: 1200, texte: '1200', genre: 'ligne' }, { hz: 1500, texte: '1500', genre: 'ligne' }, { hz: 2300, texte: '2300', genre: 'ligne' });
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
function caVisible(i) { return !!(i.el && i.el.isConnected && i.el.offsetParent !== null && i.el.getClientRects().length); }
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
 * ton() -> Hz (CW), texte(cle, fr) -> the words, hauteur (px, default 76), bas/haut (Hz), lignes (rows kept, default 80).
 * Returns { pousseLigne(bytes, pasHz), mode(m), marque(hz), efface(), rafraichit(), detruit() }.
 */
function caMonte(el, o) {
  o = o || {};
  var T = o.texte || function (c, fr) { return fr; };
  var mode = o.mode || 'sstv';
  var inst = { el: el, url: o.url || 'api/son/chute', source: o.source || function () { return 'carte'; } };
  var H = o.lignes || 80, hauteur = o.hauteur || 76, AXE = 13;
  var mem = {}; try { mem = JSON.parse(localStorage.getItem('satme.chute.reglage') || '{}') || {}; } catch (x) {}
  var contraste = mem.contraste == null ? 0.5 : mem.contraste, plancher = null, marque = null, hist = [], pas = 0, etat = 'attente', bas = 0, haut = 3000;
  el.classList.add('ca');
  el.innerHTML = '<div class="ca-tete"><b class="ca-titre"></b><span class="ca-info"></span><span class="ca-esp"></span>' +
    '<label class="ca-ctl"><span class="ca-lc"></span><input type="range" min="0" max="100" class="ca-contraste"></label>' +
    '<button type="button" class="ca-b ca-off"></button></div>' +
    '<div class="ca-zone"><canvas class="ca-c"></canvas><canvas class="ca-o"></canvas><div class="ca-msg" hidden></div></div>' +
    '<div class="ca-coupee" hidden><span class="ca-ct"></span> <button type="button" class="ca-b ca-on"></button></div>';
  var q = function (s) { return el.querySelector(s); };
  var cv = q('.ca-c'), ov = q('.ca-o'), zone = q('.ca-zone'), msg = q('.ca-msg'), rg = q('.ca-contraste');
  var cx = cv.getContext('2d'), co = ov.getContext('2d');
  inst.textes = function () {
    q('.ca-titre').textContent = T('ca_titre', 'Chute audio');
    q('.ca-lc').textContent = T('ca_contraste', 'Contraste');
    q('.ca-off').textContent = T('ca_couper', 'Couper'); q('.ca-off').title = T('ca_couper_d', 'Couper la chute d\u2019eau (moins de travail pour le navigateur)');
    q('.ca-ct').textContent = T('ca_coupee', 'Chute d\u2019eau coupée.'); q('.ca-on').textContent = T('ca_remettre', 'Remettre');
    zone.title = T('ca_clic', 'Un clic pose un repère (il ne change rien d\u2019autre) ; un double-clic l\u2019enlève.');
  };
  inst.textes();
  zone.style.height = hauteur + 'px'; rg.value = Math.round(contraste * 100);
  function portee() { var p = caPortee(mode, o); bas = p[0]; haut = Math.min(p[1], CA.haut || p[1]); if (haut <= bas) haut = bas + 1000; }
  function dims() {
    var w = Math.max(60, zone.clientWidth || 300);
    if (ov.width !== w || ov.height !== hauteur) { ov.width = w; ov.height = hauteur; }
    portee();
    var n = pas ? Math.max(8, Math.round(haut / pas) - Math.round(bas / pas) + 1) : 160;
    if (cv.width !== n || cv.height !== H) { cv.width = n; cv.height = H; redessine(); }
  }
  function ech() { return caEchelle({ contraste: contraste, plancher: plancher }); }
  function rangee(ligne) {
    var i0 = Math.round(bas / pas), i1 = i0 + cv.width - 1;
    return new ImageData(caLigneRgba(ligne, i0, i1, ech()), i1 - i0 + 1, 1);
  }
  function redessine() {
    cx.fillStyle = '#05080e'; cx.fillRect(0, 0, cv.width, cv.height);
    if (!pas) return;
    for (var k = 0; k < hist.length; k++) { var y = k; try { cx.putImageData(rangee(hist[hist.length - 1 - k]), 0, y); } catch (x) {} }
  }
  function reperes() {
    var W = ov.width, Hh = ov.height, ink = getComputedStyle(el).getPropertyValue('--texte-2') || '#9AA7B4';
    co.clearRect(0, 0, W, Hh);
    caRepere(mode, { ton: o.ton ? o.ton() : 0 }).forEach(function (m) {
      var x = caX(m.hz, bas, haut, W);
      if (m.genre === 'bande') {
        var x2 = caX(Math.min(m.hz2, haut), bas, haut, W), x1 = Math.max(0, x < 0 ? 0 : x);
        if (x2 > x1) { co.fillStyle = 'rgba(176,124,255,.13)'; co.fillRect(x1, 0, x2 - x1, Hh - AXE); co.fillStyle = 'rgba(176,124,255,.7)'; co.fillRect(x1, 0, 1, Hh - AXE); co.fillRect(x2 - 1, 0, 1, Hh - AXE); }
        if (m.texte && x2 > x1) { co.fillStyle = 'rgba(214,190,255,.9)'; co.font = '10px sans-serif'; co.fillText(m.texte, x1 + 4, 10); }
      } else if (x >= 0) {
        co.fillStyle = 'rgba(255,209,102,.75)'; co.fillRect(Math.round(x), 0, 1, Hh - AXE);
        if (m.texte) { co.fillStyle = 'rgba(255,209,102,.95)'; co.font = '10px sans-serif'; co.fillText(m.texte, Math.round(x) + 3, 10); }
      }
    });
    if (marque != null) {
      var xm = caX(marque, bas, haut, W);
      if (xm >= 0) { co.fillStyle = '#3FE0C8'; co.fillRect(Math.round(xm), 0, 1, Hh - AXE); co.font = 'bold 11px sans-serif';
        var t = Math.round(marque) + ' Hz'; co.fillText(t, Math.min(W - co.measureText(t).width - 2, Math.round(xm) + 4), Hh - AXE - 4); }
    }
    co.fillStyle = 'rgba(5,8,14,.78)'; co.fillRect(0, Hh - AXE, W, AXE);
    co.fillStyle = ink; co.font = '10px sans-serif';
    caTicks(bas, haut, Math.max(3, Math.floor(W / 70))).forEach(function (t) {
      var x = caX(t.hz, bas, haut, W); co.fillRect(Math.round(x), Hh - AXE, 1, 3);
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
    plancher = caPlancher(ligne, plancher);
    hist.push(ligne); if (hist.length > H) hist.shift();
    if (!pas) return;
    cx.drawImage(cv, 0, 0, cv.width, H - 1, 0, 1, cv.width, H - 1);
    try { cx.putImageData(rangee(ligne), 0, 0); } catch (x) {}
    reperes();
  };
  inst.mode = function (m) { if (m && m !== mode) { mode = m; dims(); redessine(); reperes(); } return mode; };
  inst.marque = function (hz) { marque = hz == null ? null : hz; reperes(); return marque; };
  inst.efface = function () { hist = []; plancher = null; redessine(); };
  inst.rafraichit = function () {
    var on = caActif(); q('.ca-tete').hidden = false; zone.hidden = !on; q('.ca-coupee').hidden = on;
    q('.ca-ctl').hidden = !on; q('.ca-off').hidden = !on;
    if (on) { dims(); redessine(); reperes(); }
  };
  inst.detruit = function () { CA.inst = CA.inst.filter(function (i) { return i !== inst; }); el.innerHTML = ''; el.classList.remove('ca'); };
  // A click puts a mark (a cursor) and nothing else; a double click takes it off. The page around may listen for « ca-clic » (the pitch).
  zone.addEventListener('click', function (ev) {
    var b = ov.getBoundingClientRect();
    var hz = inst.marque(Math.round(caHz((ev.clientX - b.left) / b.width * ov.width, bas, haut, ov.width) / 5) * 5);
    try { el.dispatchEvent(new CustomEvent('ca-clic', { bubbles: true, detail: { hz: hz, mode: mode } })); } catch (x) {}
  });
  zone.addEventListener('dblclick', function () { inst.marque(null); });
  rg.addEventListener('input', function () {
    contraste = rg.value / 100; try { localStorage.setItem('satme.chute.reglage', JSON.stringify({ contraste: contraste })); } catch (x) {}
    redessine();
  });
  q('.ca-off').addEventListener('click', function () { caRegle(false); });
  q('.ca-on').addEventListener('click', function () { caRegle(true); });
  if (window.ResizeObserver) new ResizeObserver(function () { if (caVisible(inst)) { dims(); reperes(); } }).observe(zone);
  CA.inst.push(inst);
  inst.rafraichit(); inst.etat('attente');
  if (!CA.minuterie) caPlanifie(200);
  return inst;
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
  .ca-ctl input { width:70px; margin:0; padding:0; height:12px; }
  .ca-b { font-size:11px !important; padding:1px 8px !important; border-radius:var(--r1); }
  .ca-zone { position:relative; border-radius:var(--r2); overflow:hidden; background:#05080e; border:1px solid var(--ligne); cursor:crosshair; }
  .ca-zone canvas { position:absolute; inset:0; width:100%; height:100%; display:block; }
  .ca-c { image-rendering:auto; }
  .ca-msg { position:absolute; inset:0; display:grid; place-items:center; color:var(--texte-3); font-size:12px; background:rgba(5,8,14,.55); pointer-events:none; }
  .ca-coupee { font-size:12px; color:var(--texte-3); display:flex; align-items:center; gap:8px; }
  @media (max-width:700px) { .ca-ctl, .ca-info { display:none; } }
"""
}

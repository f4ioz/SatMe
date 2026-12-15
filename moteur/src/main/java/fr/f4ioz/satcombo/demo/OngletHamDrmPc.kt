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
 * The **HamDRM tab** of SatMe-PC (« Modes » workspace): digital pictures sent in a 2.3 / 2.5 kHz single-sideband channel
 * (HamDRM / « DRM amateur », as QSSTV and EasyPal use it), received from the sound card or the dongle. **Receive only**:
 * nothing on this tab keys anything, and the only tuning it offers is the receiver's own (QO-100's downlink).
 *
 * State (synchronisation, mode, width, QAM, callsign, MER, packets), the progress of the picture under way, the picture,
 * the **QAM constellation as dots** and the **spectrum with its three frequency pilots**, the gallery of
 * `~/.satme/hamdrm/` and QO-100's suggested frequency. Read from `GET api/hamdrm` about every 1.5 s while the tab is open,
 * nothing otherwise. No page scroll at 1400×900: only the gallery and the help scroll, inside their frames; stacked on a phone.
 *
 * Plain constants: no Kotlin template and no JS template literal. French and English (the browser's language).
 */
object OngletHamDrmPc {

    val CSS = """
  .hdp { padding:8px 12px; display:flex; flex-direction:column; gap:8px; min-width:0; }
  .hdp-barre { display:flex; gap:10px; align-items:center; flex-wrap:wrap; flex:none; }
  .hdp-barre select { padding:2px 6px; }
  .hdp-etat { padding:2px 10px; border-radius:20px; font-weight:800; font-size:11px; background:var(--creux); color:var(--texte-2); }
  .hdp-etat.synchro, .hdp-etat.fac { background:color-mix(in srgb, var(--warn) 22%, transparent); color:var(--warn); }
  .hdp-etat.reception { background:color-mix(in srgb, var(--ok) 22%, transparent); color:var(--ok); }
  .hdp-tuiles { display:grid; grid-template-columns:repeat(auto-fit, minmax(104px, 1fr)); gap:6px; flex:none; }
  .hdp-t { background:var(--s2); border:1px solid var(--ligne); border-radius:var(--r3); padding:4px 9px; line-height:1.2; min-width:0; }
  .hdp-t small { display:block; color:var(--texte-3); font-size:10px; text-transform:uppercase; letter-spacing:.4px; }
  .hdp-t b { font-size:16px; font-variant-numeric:tabular-nums; white-space:nowrap; }
  .hdp-grille { display:grid; grid-template-columns:1fr; gap:8px; min-height:0; }
  .hdp-c { margin:0; padding:6px 8px; display:flex; flex-direction:column; min-height:0; min-width:0; overflow:hidden; }
  .hdp-c > b { font-size:12px; color:var(--texte-2); flex:none; }
  .hdp-c canvas { width:100%; flex:1; min-height:120px; display:block; }
  .hdp-prog { height:10px; margin:4px 0; flex:none; border-radius:4px; background:var(--creux); width:100%; display:block; }
  .hdp-image { flex:1; min-height:0; display:flex; align-items:center; justify-content:center; background:var(--creux); border-radius:8px; overflow:hidden; text-align:center; }
  .hdp-image img { max-width:100%; max-height:100%; object-fit:contain; display:block; }
  .hdp-image .petit { padding:10px; }
  .hdp-liste { flex:1; min-height:0; overflow:auto; display:grid; grid-template-columns:repeat(auto-fill, minmax(110px, 1fr)); gap:6px; align-content:start; margin-top:4px; }
  .hdp-v { background:var(--creux); border:1px solid var(--ligne); border-radius:8px; padding:3px; cursor:pointer; min-width:0; font-size:11px; line-height:1.25; }
  .hdp-v.choisie { border-color:var(--rx); }
  .hdp-v .hdp-m { height:64px; display:flex; align-items:center; justify-content:center; overflow:hidden; border-radius:5px; background:var(--s1); color:var(--texte-3); }
  .hdp-v .hdp-m img { max-width:100%; max-height:100%; display:block; }
  .hdp-v .hdp-l { display:flex; gap:4px; flex-wrap:wrap; margin-top:2px; } .hdp-v .hdp-l a, .hdp-v .hdp-l button { font-size:10px; padding:0 4px; }
  .hdp-v.partielle .hdp-n { color:var(--warn); }
  .hdp-pied { flex:none; display:flex; gap:12px; align-items:flex-start; flex-wrap:wrap; font-size:12px; color:var(--texte-2); }
  .hdp-pied > div { flex:1 1 320px; min-width:0; }
  @media (min-width:1101px) and (min-height:600px) {
    .hdp { height:100%; box-sizing:border-box; }
    .hdp .hdp-grille { flex:1; grid-template-columns:minmax(0,1.5fr) minmax(0,1fr) clamp(280px, 24vw, 380px); grid-template-rows:minmax(0,1fr); }
    .hdp .hdp-centre { display:grid; grid-template-rows:minmax(0,1fr) minmax(0,1fr); gap:8px; min-height:0; }
    .hdp .hdp-c canvas { min-height:0; }
  }
  @media (max-width:1100px) { .hdp-c canvas { height:150px; flex:none; } .hdp-image { min-height:200px; } .hdp-liste { max-height:240px; } .hdp-centre { display:flex; flex-direction:column; gap:8px; } }
"""

    val HTML = """
<div class="vue" id="v-hamdrm" hidden>
<div class="plein hdp">
  <div class="hdp-barre">
    <b style="font-size:15px" id="hd-titre">HamDRM · images numériques</b>
    <label class="petit"><input type="checkbox" id="hd-on" onchange="hdOn(this.checked)"> <span id="hd-l-on">Écouter</span></label>
    <label class="petit"><span id="hd-l-src">Source</span> <select id="hd-src" onchange="hdSource(this.value)"><option value="auto">auto</option><option value="carte">carte son</option><option value="sdr">SDR</option></select></label>
    <span class="hdp-etat" id="hd-etat">arrêté</span>
    <span class="petit" id="hd-info" style="margin-left:auto"></span>
  </div>
  <div class="hdp-tuiles" id="hd-tuiles"></div>
  <div class="hdp-grille">
    <div class="carte hdp-c">
      <b id="hd-t-image">Image</b>
      <canvas id="hd-prog" class="hdp-prog" aria-label="Segments reçus"></canvas>
      <div class="petit" id="hd-prog-l"></div>
      <div class="hdp-image" id="hd-image"></div>
    </div>
    <div class="hdp-centre">
      <div class="carte hdp-c"><b id="hd-t-const">Constellation</b><canvas id="hd-const" aria-label="Constellation"></canvas></div>
      <div class="carte hdp-c"><b><span id="hd-t-spec">Spectre</span> <span class="petit" style="font-weight:400" id="hd-t-pil">▼ pilotes de fréquence</span></b><canvas id="hd-spec" aria-label="Spectre par porteuse"></canvas></div>
    </div>
    <div class="carte hdp-c"><b><span id="hd-t-gal">Galerie</span> <span class="petit" style="font-weight:400" id="hd-gal-n"></span></b><div class="hdp-liste" id="hd-gal"></div></div>
  </div>
  <div class="hdp-pied">
    <div id="hd-qo"></div>
    <div class="hdp-aide petit" id="hd-aide"></div>
  </div>
</div>
</div>
"""

    val JS = """
const HD_T = {
  fr: { titre: 'HamDRM · images numériques', on: 'Écouter', src: 'Source', auto: 'auto (carte ou SDR)', carte: 'carte son', sdr: 'SDR',
    off: 'arrêté', silence: 'pas de son', recherche: 'recherche', synchro: 'synchro', fac: 'FAC lu', reception: 'réception',
    mode: 'Mode', largeur: 'Largeur', qam: 'QAM', indic: 'Indicatif', mer: 'MER', ecart: 'Écart DC', paquets: 'Paquets',
    image: 'Image', segments: ' segments', finVue: 'fin vue', const: 'Constellation', spec: 'Spectre', pil: '▼ pilotes de fréquence', gal: 'Galerie',
    rien: 'Aucune image pour l’instant.', rienE: 'En attente d’une émission HamDRM…', pasApercu: 'JPEG 2000 reçu : aperçu impossible ici (installer OpenJPEG, la commande opj_decompress, ou ouvrir le fichier .jp2).',
    dl: 'fichier', sup: 'supprimer', confirme: 'Supprimer cette image ?', complete: 'complète', partielle: 'partielle',
    conseil: 'Écart du porteur : retoucher la fréquence (le DC doit tomber vers 350 Hz).', perdus: 'son perdu',
    qoT: 'QO-100 : fréquence suggérée', qoTxt: 'bande étroite, segment numérique large (10 489,580 à 650 MHz, jusqu’à 2,7 kHz) : cadran 10 489,600 MHz en USB. Le signal occupe environ 0,35 à 2,9 kHz au-dessus ; le FT4 est 20 kHz plus bas.',
    qoBtn: 'Accorder la descente', qoDoppler: 'Le satellite est géostationnaire : presque pas de Doppler. Le LNB et sa dérive sont ceux du cockpit QO-100 ; « Écart DC » dit s’il faut retoucher.',
    defil: 'Satellites défilants linéaires : expérimental (le Doppler fait glisser le signal ; le poste doit le suivre).',
    jp2: 'JPEG 2000 : aperçu par OpenJPEG (opj_decompress), trouvé sur ce PC.', jp2non: 'JPEG 2000 : sans OpenJPEG, le fichier .jp2 est gardé et téléchargeable, l’aperçu manque.',
    aide: 'Réception seule, jamais d’émission. Mettre le récepteur en USB sur la fréquence de la station : le signal HamDRM (2,3 ou 2,5 kHz) est détecté tout seul (mode A ou B, 4/16/64-QAM). Les images arrivent en JPEG 2000 par paquets : la barre montre les segments reçus ; les répétitions comblent les trous. Constellation : plus les points sont petits et sur la grille, meilleure est la réception. Les fichiers sont dans ~/.satme/hamdrm/.' },
  en: { titre: 'HamDRM · digital pictures', on: 'Listen', src: 'Source', auto: 'auto (card or SDR)', carte: 'sound card', sdr: 'SDR',
    off: 'off', silence: 'no sound', recherche: 'searching', synchro: 'sync', fac: 'FAC read', reception: 'receiving',
    mode: 'Mode', largeur: 'Width', qam: 'QAM', indic: 'Callsign', mer: 'MER', ecart: 'DC offset', paquets: 'Packets',
    image: 'Picture', segments: ' segments', finVue: 'end seen', const: 'Constellation', spec: 'Spectrum', pil: '▼ frequency pilots', gal: 'Gallery',
    rien: 'No picture yet.', rienE: 'Waiting for a HamDRM transmission…', pasApercu: 'JPEG 2000 received: no preview here (install OpenJPEG, the opj_decompress command, or open the .jp2 file).',
    dl: 'file', sup: 'delete', confirme: 'Delete this picture?', complete: 'complete', partielle: 'partial',
    conseil: 'Carrier offset: retune (the DC should land near 350 Hz).', perdus: 'sound lost',
    qoT: 'QO-100: suggested frequency', qoTxt: 'narrowband, wide digital segment (10,489.580 to 650 MHz, up to 2.7 kHz): dial 10,489.600 MHz in USB. The signal takes about 0.35 to 2.9 kHz above it; FT4 sits 20 kHz lower.',
    qoBtn: 'Tune the downlink', qoDoppler: 'The satellite is geostationary: almost no Doppler. The LNB and its drift are the QO-100 cockpit’s; « DC offset » tells whether to retune.',
    defil: 'Linear LEO satellites: experimental (Doppler slides the signal; the rig has to follow it).',
    jp2: 'JPEG 2000: previewed with OpenJPEG (opj_decompress), found on this PC.', jp2non: 'JPEG 2000: without OpenJPEG the .jp2 file is kept and downloadable, the preview is missing.',
    aide: 'Receive only, never any transmission. Put the receiver in USB on the station’s frequency: the HamDRM signal (2.3 or 2.5 kHz) is detected by itself (mode A or B, 4/16/64-QAM). Pictures come as JPEG 2000 in packets: the bar shows the segments received; repeats fill the gaps. Constellation: the smaller the dots and the closer to the grid, the better the reception. Files are in ~/.satme/hamdrm/.' } };
let HD = null, HDCHOIX = '', HDVU = '';
function hdL() { return HD_T[((navigator.language || 'fr').slice(0, 2)) === 'en' ? 'en' : 'fr']; }
function hdOuvert() { const v = g('v-hamdrm'); return !!v && !v.hidden; }
function hdOn(on) { post('api/hamdrm?on=' + (on ? 1 : 0)).then(function () { hdTic(true); }); }
function hdSource(v) { post('api/hamdrm?source=' + v).then(function () { hdTic(true); }); }
async function hdSupprime(id) { if ((await msgDemande(hdL().confirme))) post('api/hamdrm?supprime=' + encodeURIComponent(id)).then(function () { if (HDCHOIX === id) HDCHOIX = ''; hdTic(true); }); }
function hdChoisis(id) { HDCHOIX = id; hdRendImage(); hdRendGalerie(); }
function hdNb(x, d) { return x == null ? '–' : Number(x).toFixed(d); }
function hdCanevas(cv) {
  const w = cv.clientWidth || 160, h = cv.clientHeight || 120, r = window.devicePixelRatio || 1;
  if (cv.width !== Math.round(w * r) || cv.height !== Math.round(h * r)) { cv.width = Math.round(w * r); cv.height = Math.round(h * r); }
  const c = cv.getContext('2d'); c.setTransform(r, 0, 0, r, 0, 0); c.clearRect(0, 0, w, h);
  return { c: c, w: w, h: h };
}
function hdCouleur(n, d) { return getComputedStyle(document.documentElement).getPropertyValue(n).trim() || d; }
// The constellation: one dot per received cell (mean power 1), the ideal grid of the QAM behind.
function hdConstellation() {
  const cv = g('hd-const'); const k = hdCanevas(cv), c = k.c, w = k.w, h = k.h;
  const pts = (HD && HD.constellation) || [], qam = (HD && HD.qam) || 16;
  const m = Math.min(w, h), cx = w / 2, cy = h / 2, E = 1.7, e = m / (2 * E);
  c.strokeStyle = hdCouleur('--ligne', '#22303B'); c.lineWidth = 1; c.beginPath(); c.moveTo(0, cy); c.lineTo(w, cy); c.moveTo(cx, 0); c.lineTo(cx, h); c.stroke();
  const cote = qam === 64 ? 8 : qam === 16 ? 4 : 2, ech = Math.sqrt(3 / (2 * (qam - 1)));
  c.strokeStyle = hdCouleur('--ligne-forte', '#2F4150'); c.setLineDash([2, 4]);
  for (let i = 0; i < cote; i++) { const v = (2 * i - (cote - 1)) * ech, X = cx + v * e, Y = cy - v * e; c.beginPath(); c.moveTo(X, 0); c.lineTo(X, h); c.moveTo(0, Y); c.lineTo(w, Y); c.stroke(); }
  c.setLineDash([]);
  c.fillStyle = hdCouleur('--rx', '#3FE0C8'); c.globalAlpha = 0.65;
  for (let i = 0; i + 1 < pts.length; i += 2) { const x = cx + pts[i] * e, y = cy - pts[i + 1] * e; if (x < 0 || y < 0 || x > w || y > h) continue; c.fillRect(x - 1, y - 1, 2.2, 2.2); }
  c.globalAlpha = 1;
}
// The spectrum by carrier (dB under the strongest), the occupied range in clear, the three frequency pilots marked.
function hdSpectre() {
  const cv = g('hd-spec'); const k = hdCanevas(cv), c = k.c, w = k.w, h = k.h;
  const sp = (HD && HD.spectre) || [], n = sp.length; if (!n) return;
  const bas = -40, kx = function (i) { return (i + 0.5) * w / n; }, hy = function (db) { return h - 12 - (h - 16) * Math.max(0, Math.min(1, (db - bas) / -bas)); };
  const de = HD.porteuses && HD.porteuses.length ? HD.porteuses[0] : 0, a = HD.porteuses && HD.porteuses.length ? HD.porteuses[1] : -1;
  if (a >= de) { c.fillStyle = hdCouleur('--creux', '#0D151C'); c.fillRect(kx(de) - w / n / 2, 0, kx(a) - kx(de) + w / n, h - 12); }
  c.fillStyle = hdCouleur('--rx', '#3FE0C8');
  for (let i = 0; i < n; i++) { const y = hy(sp[i]); c.globalAlpha = i >= de && i <= a ? 0.9 : 0.35; c.fillRect(kx(i) - w / n / 2 + 0.5, y, Math.max(1, w / n - 1), h - 12 - y); }
  c.globalAlpha = 1;
  const wn = hdCouleur('--warn', '#FFB454'); c.strokeStyle = wn; c.fillStyle = wn; c.lineWidth = 1.5; c.font = '10px monospace'; c.textAlign = 'center';
  for (const p of (HD.pilotes || [])) { c.beginPath(); c.moveTo(kx(p), 2); c.lineTo(kx(p), h - 12); c.stroke(); c.fillText('▼', kx(p), 11); }
  c.fillStyle = hdCouleur('--texte-2', '#9AA9B6'); c.textAlign = 'left'; c.fillText(Math.round(de * HD.ecartHz + HD.dcHz) + ' Hz', 2, h - 2);
  c.textAlign = 'right'; c.fillText(Math.round(a * HD.ecartHz + HD.dcHz) + ' Hz', w - 2, h - 2);
}
// The segments of the picture under way: one cell each, filled when received.
function hdProgres() {
  const cv = g('hd-prog'); const k = hdCanevas(cv), c = k.c, w = k.w, h = k.h, im = HD && HD.image, L = hdL();
  if (!im || !im.segments || !im.segments.length) { txt('hd-prog-l', ''); return; }
  const s = im.segments, n = s.length;
  c.fillStyle = hdCouleur('--rx', '#3FE0C8');
  for (let i = 0; i < n; i++) if (s[i]) { const x0 = Math.floor(i * w / n), x1 = Math.max(x0 + 1, Math.floor((i + 1) * w / n)); c.fillRect(x0, 0, x1 - x0, h); }
  txt('hd-prog-l', (im.indicatif ? im.indicatif + ' · ' : '') + im.recus + ' / ' + im.attendus + L.segments + (im.fin ? '' : ' …'));
}
function hdRendImage() {
  const L = hdL(), el = g('hd-image'), gal = (HD && HD.galerie) || [];
  const it = gal.find(function (x) { return x.id === HDCHOIX; }) || gal[0];
  const cle = it ? it.id + '|' + (it.png || '') + '|' + (HD.version || 0) + '|' + (HD.jp2Externe ? 1 : 0) : 'rien|' + (HD && HD.actif ? 1 : 0);
  if (cle === HDVU) return; HDVU = cle;
  if (!it) { el.innerHTML = '<span class="petit">' + (HD && HD.actif ? L.rienE : L.rien) + '</span>'; return; }
  if (it.png) el.innerHTML = '<img alt="' + esc(it.indicatif || '') + '" src="api/hamdrm/fichier?nom=' + encodeURIComponent(it.png) + '&v=' + (HD.version || 0) + '">';
  else el.innerHTML = '<span class="petit">' + L.pasApercu + (it.fichier ? ' <a href="api/hamdrm/fichier?dl=1&nom=' + encodeURIComponent(it.fichier) + '">' + esc(it.fichier) + '</a>' : '') + '</span>';
}
function hdRendGalerie() {
  const L = hdL(), gal = (HD && HD.galerie) || [], el = g('hd-gal');
  txt('hd-gal-n', gal.length ? '(' + gal.length + ')' : '');
  const sel = HDCHOIX || (gal[0] && gal[0].id);
  el.innerHTML = gal.map(function (it) {
    const miniature = it.png ? '<img loading="lazy" alt="" src="api/hamdrm/fichier?nom=' + encodeURIComponent(it.png) + '">' : 'JP2';
    const heure = (it.heure || '').replace('T', ' ').replace('Z', '').slice(5, 16);
    return '<div class="hdp-v' + (it.id === sel ? ' choisie' : '') + (it.complet ? '' : ' partielle') + '" data-id="' + esc(it.id) + '">' +
      '<div class="hdp-m">' + miniature + '</div>' +
      '<div class="hdp-n"><b>' + esc(it.indicatif || '?') + '</b> ' + (it.complet ? L.complete : L.partielle + ' ' + it.segmentsRecus + '/' + it.segmentsAttendus) + '</div>' +
      '<div>' + esc(heure) + '</div>' +
      '<div class="hdp-l">' + (it.fichier ? '<a href="api/hamdrm/fichier?dl=1&nom=' + encodeURIComponent(it.fichier) + '" onclick="event.stopPropagation()">' + L.dl + '</a>' : '') +
      '<button type="button" class="discret" data-sup="' + esc(it.id) + '">' + L.sup + '</button></div></div>';
  }).join('');
  for (const e of el.querySelectorAll('.hdp-v')) e.onclick = function () { hdChoisis(e.dataset.id); };
  for (const b of el.querySelectorAll('[data-sup]')) b.onclick = function (ev) { ev.stopPropagation(); hdSupprime(b.dataset.sup); };
}
function hdRend() {
  const L = hdL(); if (!HD) return;
  txt('hd-titre', L.titre); txt('hd-l-on', L.on); txt('hd-l-src', L.src);
  const so = g('hd-src').options; so[0].text = L.auto; so[1].text = L.carte; so[2].text = L.sdr;
  if (document.activeElement !== g('hd-on')) g('hd-on').checked = !!HD.actif;
  if (document.activeElement !== g('hd-src')) g('hd-src').value = HD.source || 'auto';
  const ph = HD.phase || 'off', e = g('hd-etat'); e.className = 'hdp-etat ' + ph; txt('hd-etat', L[ph] || ph);
  txt('hd-info', (HD.perdus ? L.perdus + ' ' + HD.perdus + ' · ' : '') + (HD.erreur || ''));
  const dc = HD.dcHz == null ? null : HD.dcHz - 350;
  const t = [[L.mode, HD.mode || '–'], [L.largeur, HD.largeur ? String(HD.largeur).replace('.', ',') + ' kHz' : '–'], [L.qam, HD.qam ? HD.qam + '-QAM' : '–'],
    [L.indic, HD.indicatif || '–'], [L.mer, HD.mer == null ? '–' : hdNb(HD.mer, 1) + ' dB'], [L.ecart, dc == null ? '–' : (dc > 0 ? '+' : '') + Math.round(dc) + ' Hz'],
    [L.paquets, HD.paquets == null ? '–' : (HD.paquetsBons || 0) + ' / ' + HD.paquets]];
  g('hd-tuiles').innerHTML = t.map(function (x) { return '<div class="hdp-t"><small>' + esc(x[0]) + '</small><b>' + esc(String(x[1])) + '</b></div>'; }).join('');
  txt('hd-t-image', L.image); txt('hd-t-const', L.const + (HD.qam ? ' · ' + HD.qam + '-QAM' : '')); txt('hd-t-spec', L.spec); txt('hd-t-pil', L.pil); txt('hd-t-gal', L.gal);
  hdRendImage(); hdRendGalerie(); hdProgres(); hdConstellation(); hdSpectre();
  const mhzq = (HD.descenteQo100Hz || 10489600000) / 1e6;
  g('hd-qo').innerHTML = '<b>' + L.qoT + '</b> : ' + esc(L.qoTxt) + ' <button type="button" id="hd-qo-b" onclick="hdQo()">' + L.qoBtn + ' ' + mhzq.toFixed(3).replace('.', ',') + '</button><br>' +
    esc(L.qoDoppler) + ' ' + esc(L.defil) + '<br><span style="opacity:.8">' + esc(HD.jp2Externe ? L.jp2 : L.jp2non) + '</span>';
  txt('hd-aide', L.aide);
}
function hdQo() { post('api/qo100/frequence?hz=' + ((HD && HD.descenteQo100Hz) || 10489600000)); }
async function hdTic(force) {
  if (!hdOuvert() && !force) return;
  try { HD = await (await fetch('api/hamdrm')).json(); } catch (x) { return; }
  if (HD.present === false) return;
  hdRend();
}
setInterval(hdTic, 1500);
if (window.ResizeObserver) new ResizeObserver(function () { if (hdOuvert() && HD) { hdConstellation(); hdSpectre(); hdProgres(); } }).observe(g('v-hamdrm'));
"""
}

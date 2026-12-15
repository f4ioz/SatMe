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
 * The telemetry tab's « Direct » panel: reception band (satellite, AOS/LOS, elevation/azimuth, RX frequency with
 * Doppler, level and quality, rate and mode, « receiving / silence since N s »), the pass's counters with two small
 * curves, the SSDV pictures filling up, the latest decoded telemetry and a scrolling log.
 *
 * Read from `GET api/telemesure/direct` (light; the server samples the decoders' counters once a second): every
 * second while a pass runs or something is heard, every 5 s otherwise, and only while the tab is open and the
 * browser tab visible. The page is French; [TEXTES] holds the English too (language from `localStorage.langue`,
 * else the browser's).
 *
 * Put into [PagePc.HTML]; no Kotlin template in the script (no dollar-brace). Its pure helpers run under node in
 * the tests.
 */
object DirectTlmJs {

    const val CSS = """
  /* ---------------------------------------------------------------- Telemetry › Direct (DirectTlmJs) */
  .tdr { display:grid; gap:10px; grid-template-columns:minmax(0,1fr) minmax(0,1.25fr) minmax(0,1fr); grid-template-rows:auto minmax(0,1fr); height:100%; box-sizing:border-box; padding-bottom:6px; }
  .tdr > .carte { margin:0; min-height:0; overflow:auto; }
  .tdr .tdr-ban { grid-column:1 / -1; display:flex; flex-wrap:wrap; gap:6px 18px; align-items:center; overflow:visible; }
  .tdr .tdr-col { display:flex; flex-direction:column; gap:10px; min-height:0; }
  .tdr .tdr-col > .carte { margin:0; flex:1 1 0; min-height:0; overflow:auto; }
  .td-ban-in { display:contents; }
  .td-coupe { flex-basis:100%; display:flex; flex-wrap:wrap; gap:6px 10px; align-items:center; font-size:var(--fs-s); color:var(--texte-2); }
  .td-coupe[hidden] { display:none; }
  .td-etat { font-size:15px; font-weight:700; padding:4px 12px; border-radius:20px; background:var(--s3); white-space:nowrap; }
  .td-etat.rx { background:color-mix(in srgb, var(--ok) 24%, transparent); color:var(--vert); }
  .td-etat.rx::before { content:'● '; animation:td-pouls 1.2s infinite; }
  .td-etat.sig { background:color-mix(in srgb, var(--cyan) 20%, transparent); color:var(--cyan); }
  .td-etat.sil { background:color-mix(in srgb, var(--warn) 22%, transparent); color:var(--warn); }
  .td-etat.off { background:color-mix(in srgb, var(--danger) 16%, transparent); color:var(--rose); }
  @keyframes td-pouls { 50% { opacity:.3; } }
  .td-t { display:flex; flex-direction:column; line-height:1.15; min-width:0; }
  .td-t b { font-size:15px; font-variant-numeric:tabular-nums; white-space:nowrap; }
  .td-t span { font-size:var(--fs-s); color:var(--texte-2); white-space:nowrap; }
  .td-cpt { display:grid; grid-template-columns:repeat(3, minmax(0,1fr)); gap:6px; margin:6px 0; }
  .td-cpt > div { background:var(--s3); border-radius:var(--r2); padding:5px 8px; display:flex; flex-direction:column; }
  .td-cpt b { font-size:20px; font-variant-numeric:tabular-nums; line-height:1.1; }
  .td-cpt span { font-size:var(--fs-s); color:var(--texte-2); }
  .td-cpt .mal b { color:var(--rose); }
  .td-cpt .bien b { color:var(--vert); }
  .td-svg { display:block; width:100%; height:34px; background:var(--s3); border-radius:var(--r1); margin-top:2px; }
  .td-svg polyline { fill:none; stroke:var(--cyan); stroke-width:1.5; vector-effect:non-scaling-stroke; }
  .td-svg.ec polyline { stroke:var(--ambre); }
  .td-svg line { stroke:var(--ligne); stroke-width:1; vector-effect:non-scaling-stroke; }
  .td-img { background:var(--s3); border-radius:var(--r2); padding:6px; margin-bottom:8px; display:grid; grid-template-columns:minmax(0,38%) minmax(0,1fr); gap:8px; }
  .td-img img { width:100%; height:auto; border-radius:var(--r1); background:#7f7f7f; display:block; }
  .td-bar { display:flex; height:10px; border-radius:3px; overflow:hidden; background:var(--s1); margin:4px 0; }
  .td-bar span { display:block; height:100%; background:var(--cyan); }
  .td-bar span.vide { background:transparent; }
  .td-jr { font-size:var(--fs-s); line-height:1.35; }
  .td-jr > div { display:flex; gap:8px; border-top:1px solid var(--ligne); padding:2px 0; }
  .td-jr > div:first-child { border-top:none; }
  .td-jr time { color:var(--texte-2); font-variant-numeric:tabular-nums; flex:none; }
  .td-jr .k-image b, .td-jr .k-voix b { color:var(--vert); }
  .td-jr .k-silence { color:var(--warn); }
  .td-jr .k-calage { color:var(--ambre); }
  .td-tlm { border-top:1px solid var(--ligne); padding:4px 0; font-size:var(--fs-s); }
  .td-tlm:first-child { border-top:none; }
  .td-m { display:flex; flex-wrap:wrap; gap:2px 12px; margin-top:2px; }
  .td-m i { font-style:normal; color:var(--texte-2); } .td-m b { margin-left:3px; }
  @media (max-width: 1000px) { .tdr { display:block; height:auto; } .tdr > .carte, .tdr .tdr-col > .carte { margin-bottom:10px; } }
"""

    const val HTML = """
  <div class="st-pan" id="tl-p-direct">
    <div class="tdr">
      <div class="carte tdr-ban"><div class="td-ban-in" id="td-ban"></div><div class="td-coupe" id="td-coupe" hidden><span data-td="coupe.choisir">Aucun décodeur ne tourne. En lancer un :</span><button type="button" data-td="coupe.paq" onclick="tdVers('tl-p-paq')">Paquets FSK · GMSK ›</button><button type="button" data-td="coupe.blu" onclick="tdVers('tl-p-blu')">SSDV en BLU ›</button><button type="button" data-td="coupe.bpsk" onclick="tdVers('tl-p-bpsk')">BPSK 1200 bit/s ›</button></div></div>
      <div class="carte"><div class="t" data-td="t-compteurs">Ce passage</div><div id="td-cpt"></div></div>
      <div class="carte"><div class="t" data-td="t-images">Images SSDV</div><div id="td-img"></div></div>
      <div class="tdr-col">
        <div class="carte"><div class="t" data-td="t-tlm">Télémesure décodée</div><div id="td-tlm"></div></div>
        <div class="carte"><div class="t" data-td="t-journal">Journal</div><div class="td-jr" id="td-jr"></div></div>
      </div>
    </div>
  </div>
"""

    const val JS = """
// ---- Telemetry › Direct: the pass live (DirectTlmJs)
const TDT = {
  fr: {
    'btn': 'Direct', 'btn.titre': 'Le passage en direct : réception, compteurs, images SSDV, télémesure et journal',
    't-compteurs': 'Ce passage', 't-images': 'Images SSDV', 't-tlm': 'Télémesure décodée', 't-journal': 'Journal',
    'e.reception': 'EN RÉCEPTION', 'e.signal': 'Signal vu', 'e.silence': 'Silence depuis {0}', 'e.ecoute': 'À l’écoute',
    'e.attente': 'Attente du passage', 'e.coupe': 'Décodeur coupé',
    'coupe.aide': 'Coche « Décoder les paquets » (onglet Paquets) ou le décodeur SSDV en BLU.',
    'coupe.choisir': 'Aucun décodeur ne tourne. En lancer un :', 'coupe.paq': 'Paquets FSK · GMSK ›', 'coupe.blu': 'SSDV en BLU ›', 'coupe.bpsk': 'BPSK 1200 bit/s ›',
    'sat': 'satellite', 'aucun': 'aucun satellite suivi', 'aos': 'AOS dans {0}', 'los': 'LOS dans {0}', 'aos.passe': 'passage terminé',
    'elaz': 'élévation / azimut', 'rx': 'réception (Doppler compris)', 'doppler': 'Doppler {0} kHz',
    'niveau': 'niveau', 'snr': 'au-dessus du bruit', 'snr.ton': 'écart des tons', 'snr.porteuse': 'porteuse',
    'mode': 'mode', 'debit': '{0} bit/s',
    'dernier': 'dernier paquet', 'il.y.a': 'il y a {0}', 'jamais': 'aucun encore',
    'trames': 'trames décodées', 'crc.ok': 'CRC corrects', 'crc.faux': 'CRC en erreur', 'doublons': 'doublons SSDV', 'ssdv': 'paquets SSDV', 'voix': 'paquets de voix',
    'cadence': 'cadence : {0} par minute', 'courbe.t': 'dernières 5 minutes', 'ecart': 'écart de fréquence', 'ecart.t': 'écart mesuré, 5 min',
    'calage': 'Calage auto de la fréquence', 'calage.aide': 'Corrige lentement la fréquence de RÉCEPTION d’après l’écart mesuré sur les trames valides (jamais l’émission).',
    'calage.val': 'calage auto : {0} Hz', 'calage.attente': 'calage auto : en attente de trames', 'calage.silence': 'calage auto : en pause (silence)',
    'calage.plafond': 'calage auto : plafond atteint ({0} Hz)', 'calage.suspendu': 'calage suspendu : réglage manuel', 'j.manuel': 'Réglage manuel détecté : calage auto suspendu', 'calage.indispo': 'calage auto : poste non piloté (conseil seulement)',
    'img.vide': 'Aucune image SSDV reçue.', 'img.n': 'image n° {0}', 'img.complete': 'complète', 'img.partielle': 'partielle',
    'img.paquets': '{0}/{1} paquets · {2} %', 'img.ce': '+{0} ce passage', 'img.manque': '{0} manquants',
    'tlm.vide': 'Aucune trame de télémesure pour l’instant.', 'tlm.maj': 'mis à jour à {0}',
    'j.vide': 'Rien pour l’instant.', 'j.tlm': 'Télémesure {0} ({1} octets)', 'j.trame': 'Trame {0} ({1} octets)',
    'j.ssdv': 'Image n° {0} : {1} paquets ({2})', 'j.image': 'Image n° {0} complète', 'j.voix': 'Message vocal CODEC2 reçu ({1} s, {2} paquets)',
    'j.passage': 'Nouveau passage : {0}', 'j.silence': 'Silence depuis {0} s', 'j.reprise': 'Réception reprise', 'j.calage': 'Calage auto {0} Hz (total {1} Hz)'
  },
  en: {
    'btn': 'Live', 'btn.titre': 'The pass live: reception, counters, SSDV pictures, telemetry and log',
    't-compteurs': 'This pass', 't-images': 'SSDV pictures', 't-tlm': 'Decoded telemetry', 't-journal': 'Log',
    'e.reception': 'RECEIVING', 'e.signal': 'Signal seen', 'e.silence': 'Silent for {0}', 'e.ecoute': 'Listening',
    'e.attente': 'Waiting for the pass', 'e.coupe': 'Decoder off',
    'coupe.aide': 'Tick “Decode packets” (Packets tab) or the SSDV-in-USB decoder.',
    'coupe.choisir': 'No decoder is running. Start one:', 'coupe.paq': 'FSK · GMSK packets ›', 'coupe.blu': 'SSDV in USB ›', 'coupe.bpsk': 'BPSK 1200 bit/s ›',
    'sat': 'satellite', 'aucun': 'no satellite followed', 'aos': 'AOS in {0}', 'los': 'LOS in {0}', 'aos.passe': 'pass over',
    'elaz': 'elevation / azimuth', 'rx': 'receiving (Doppler included)', 'doppler': 'Doppler {0} kHz',
    'niveau': 'level', 'snr': 'above the noise', 'snr.ton': 'tone spacing', 'snr.porteuse': 'carrier',
    'mode': 'mode', 'debit': '{0} bit/s',
    'dernier': 'last packet', 'il.y.a': '{0} ago', 'jamais': 'none yet',
    'trames': 'frames decoded', 'crc.ok': 'CRC good', 'crc.faux': 'CRC errors', 'doublons': 'SSDV duplicates', 'ssdv': 'SSDV packets', 'voix': 'voice packets',
    'cadence': 'rate: {0} per minute', 'courbe.t': 'last 5 minutes', 'ecart': 'frequency offset', 'ecart.t': 'measured offset, 5 min',
    'calage': 'Automatic frequency tuning', 'calage.aide': 'Slowly corrects the RECEIVE frequency from the offset measured on valid frames (never the transmit one).',
    'calage.val': 'auto tuning: {0} Hz', 'calage.attente': 'auto tuning: waiting for frames', 'calage.silence': 'auto tuning: paused (silence)',
    'calage.plafond': 'auto tuning: limit reached ({0} Hz)', 'calage.suspendu': 'tuning suspended: manual setting', 'j.manuel': 'Manual setting detected: auto tuning suspended', 'calage.indispo': 'auto tuning: rig not driven (advice only)',
    'img.vide': 'No SSDV picture received.', 'img.n': 'picture #{0}', 'img.complete': 'complete', 'img.partielle': 'partial',
    'img.paquets': '{0}/{1} packets · {2} %', 'img.ce': '+{0} this pass', 'img.manque': '{0} missing',
    'tlm.vide': 'No telemetry frame yet.', 'tlm.maj': 'updated at {0}',
    'j.vide': 'Nothing yet.', 'j.tlm': 'Telemetry {0} ({1} bytes)', 'j.trame': 'Frame {0} ({1} bytes)',
    'j.ssdv': 'Picture #{0}: {1} packets ({2})', 'j.image': 'Picture #{0} complete', 'j.voix': 'CODEC2 voice message received ({1} s, {2} packets)',
    'j.passage': 'New pass: {0}', 'j.silence': 'Silent for {0} s', 'j.reprise': 'Reception resumed', 'j.calage': 'Auto tuning {0} Hz (total {1} Hz)'
  }
};
function tdLang() {
  let l = '';
  try { l = localStorage.getItem('langue') || ''; } catch (x) {}
  return (l || navigator.language || 'fr').slice(0, 2).toLowerCase() === 'en' ? 'en' : 'fr';
}
/** From the Direct panel to the sub-tab of a decoder (its tick box is there). */
function tdVers(p) { const b = document.querySelector('#v-tlm .st-nav button[data-p="' + p + '"]'); if (b) b.click(); }
function td(k) {
  const t = TDT[tdLang()];
  let s = (t && t[k]) || TDT.fr[k] || k;
  for (let i = 1; i < arguments.length; i++) s = s.split('{' + (i - 1) + '}').join(arguments[i]);
  return s;
}
/** Seconds as « 12 s », « 3 min 05 s ». */
function tdSec(s) {
  s = Math.max(0, Math.round(s));
  return s < 60 ? s + ' s' : Math.floor(s / 60) + ' min ' + String(s % 60).padStart(2, '0') + ' s';
}
function tdSigne(n) { return (n > 0 ? '+' : '') + n; }
/** A polyline in a 120 x 30 box from numbers (null: a gap); [centre]: a zero line, the curve centred on it. */
function tdCourbe(v, centre, cls) {
  const l = v.filter(x => x != null);
  if (!l.length) return '<svg class="td-svg ' + (cls || '') + '" viewBox="0 0 120 30" preserveAspectRatio="none"></svg>';
  let lo = Math.min.apply(null, l), hi = Math.max.apply(null, l);
  if (centre) { const m = Math.max(Math.abs(lo), Math.abs(hi), 50); lo = -m; hi = m; } else { lo = 0; hi = Math.max(hi, 3); }
  const pts = []; let seg = '';
  v.forEach((x, i) => {
    if (x == null) { if (seg) pts.push(seg); seg = ''; return; }
    seg += (i * 120 / (v.length - 1)).toFixed(1) + ',' + (28 - (x - lo) / (hi - lo) * 26).toFixed(1) + ' ';
  });
  if (seg) pts.push(seg);
  return '<svg class="td-svg ' + (cls || '') + '" viewBox="0 0 120 30" preserveAspectRatio="none">' + (centre ? '<line x1="0" x2="120" y1="15" y2="15"/>' : '') +
    pts.map(p => '<polyline points="' + p + '"/>').join('') + '</svg>';
}
/** The journal line for an event. */
function tdLigne(e) {
  const k = e.k;
  const txt = k === 'tlm' ? td('j.tlm', e.a, e.b) : k === 'trame' ? td('j.trame', e.a, e.b) : k === 'ssdv' ? td('j.ssdv', e.a, e.b, e.c) :
    k === 'image' ? td('j.image', e.a) : k === 'voix' ? td('j.voix', e.a, Math.round(parseFloat(e.b) * 10) / 10, e.c) : k === 'passage' ? td('j.passage', e.a) :
    k === 'silence' ? td('j.silence', e.a) : k === 'reprise' ? td('j.reprise') : k === 'manuel' ? td('j.manuel') : k === 'calage' ? td('j.calage', tdSigne(parseInt(e.a, 10)), tdSigne(parseInt(e.b, 10))) : k;
  return '<div class="k-' + esc(k) + '"><time>' + hm(e.t, true) + '</time><span>' + (k === 'image' || k === 'voix' ? '<b>' + esc(txt) + '</b>' : esc(txt)) + '</span></div>';
}
let TD = null, tdDecalage = 0, tdTours = 0;
const tdVu = {};
function tdPose(id, html) { if (tdVu[id] !== html) { tdVu[id] = html; g(id).innerHTML = html; } }
async function tdTic(force) {
  if (document.hidden || g('v-tlm').hidden || g('tl-p-direct').hidden) return;
  const rx = TD && TD.rx;
  const vif = rx && (rx.enVue || rx.etat === 'reception' || rx.etat === 'signal');
  // Every second while something happens, every 5 s otherwise.
  if (!force && !vif && (tdTours++ % 5) !== 0) { tdRend(); return; }
  let j = null;
  try { j = await (await fetch('api/telemesure/direct')).json(); } catch (x) {}
  if (j && j.ok) { TD = j; tdDecalage = j.t - Date.now(); }
  tdRend();
}
setInterval(tdTic, 1000);
async function tdCalage(on) { await tlmPost('calage?on=' + (on ? 1 : 0)); tdTic(true); }
function tdRend() {
  const j = TD;
  document.querySelectorAll('[data-td]').forEach(e => { const t = td(e.dataset.td); if (e.textContent !== t) e.textContent = t; });
  if (!j) return;
  const now = Date.now() + tdDecalage, rx = j.rx || {}, c = j.compteurs || {}, ca = j.calage || {};
  const sil = rx.derniereMs ? (now - rx.derniereMs) / 1000 : -1;
  const t = (v, l, tip) => '<div class="td-t"' + (tip ? ' title="' + escA(tip) + '"' : '') + '><b>' + v + '</b><span>' + l + '</span></div>';
  // Reception band.
  let etat = rx.etat, cls = 'off', lib = td('e.coupe');
  if (etat === 'reception') { cls = 'rx'; lib = td('e.reception'); } else if (etat === 'signal') { cls = 'sig'; lib = td('e.signal'); }
  else if (etat === 'silence' || (rx.derniereMs && etat !== 'coupe' && rx.enVue)) { cls = 'sil'; lib = td('e.silence', tdSec(sil)); }
  else if (etat === 'ecoute') { cls = ''; lib = td('e.ecoute'); } else if (etat === 'attente') { cls = ''; lib = td('e.attente'); }
  else if (rx.derniereMs && etat !== 'coupe') { cls = 'sil'; lib = td('e.silence', tdSec(sil)); }
  let h = '<span class="td-etat ' + cls + '"' + (etat === 'coupe' ? ' title="' + escA(td('coupe.aide')) + '"' : '') + '>' + esc(lib) + '</span>';
  h += t(esc(rx.satellite || '—'), rx.satellite ? (rx.norad ? 'NORAD ' + rx.norad : '') : td('aucun'));
  const dt = rx.enVue ? (rx.losMs ? td('los', tdSec((rx.losMs - now) / 1000)) : '') : (rx.aosMs > now ? td('aos', tdSec((rx.aosMs - now) / 1000)) : rx.satellite ? td('aos.passe') : '');
  h += t(dt || '—', rx.aosMs ? hm(rx.aosMs) + ' → ' + hm(rx.losMs) : '');
  h += t(rx.el == null ? '—' : rx.el.toFixed(1) + '° / ' + Math.round(rx.az) + '°', td('elaz'));
  h += t(rx.rxHz ? mhz(rx.rxHz) + ' MHz' : '—', rx.dopplerHz != null ? td('doppler', (rx.dopplerHz / 1000).toFixed(2).replace('.', ',')) : td('rx'),
    td('rx') + (rx.sourceRx ? ' · ' + rx.sourceRx : ''));
  if (rx.decodeur) {
    h += t(rx.niveauDb != null ? Math.round(rx.niveauDb) + ' dB' : '—', td('niveau'));
    h += t(rx.snrDb != null ? rx.snrDb.toFixed(1).replace('.', ',') + ' dB' : '—', td('snr' + (rx.snrType === 'ton' ? '.ton' : rx.snrType === 'porteuse' ? '.porteuse' : '')));
    h += t(esc(rx.mode || '—'), rx.debit ? td('debit', rx.debit) : td('mode'));
  }
  h += t(rx.derniereMs ? td('il.y.a', tdSec(sil)) : td('jamais'), td('dernier'));
  // Automatic tuning: the box and its words.
  let cm = '';
  if (ca.option) {
    cm = ca.etat === 'suspendu' ? td('calage.suspendu') : ca.etat === 'silence' ? td('calage.silence') : ca.disponible === false ? td('calage.indispo') : ca.etat === 'plafond' ? td('calage.plafond', tdSigne(ca.cumulHz)) :
      ca.etat === 'attente' || ca.etat === 'mesure' && !ca.cumulHz ? td('calage.attente') : td('calage.val', tdSigne(ca.cumulHz || 0));
  }
  h += '<label class="petit" style="margin-left:auto" title="' + escA(td('calage.aide')) + '"><input type="checkbox" id="td-calage" ' + (ca.option ? 'checked ' : '') +
    'onchange="tdCalage(this.checked)"> ' + esc(td('calage')) + '</label>' + (cm ? '<b class="petit" style="color:var(--ambre)">' + esc(cm) + '</b>' : '');
  if (document.activeElement && document.activeElement.id === 'td-calage') { /* the tick of the box left alone */ }
  else tdPose('td-ban', h);
  const cq = g('td-coupe'); if (cq && cq.hidden !== (cls !== 'off')) cq.hidden = cls !== 'off';
  // Counters.
  const cb = (v, l, k) => '<div class="' + (k || '') + '"><b>' + v + '</b><span>' + esc(l) + '</span></div>';
  const ec = j.courbeEcart || [];
  const ecv = ec.filter(x => x != null);
  tdPose('td-cpt', '<div class="td-cpt">' + cb(c.trames || 0, td('crc.ok'), 'bien') + cb(c.crcFaux || 0, td('crc.faux'), c.crcFaux ? 'mal' : '') + cb(c.doublons || 0, td('doublons')) +
    cb(c.ssdv || 0, td('ssdv')) + cb(c.voix || 0, td('voix')) + cb(c.parMinute || 0, td('cadence', '').replace(/\s*:?\s*$/, '').replace(/^.*?:\s*/, '') || '/min') + '</div>' +
    '<div class="petit">' + esc(td('cadence', c.parMinute || 0)) + ' · ' + esc(td('courbe.t')) + '</div>' + tdCourbe(j.courbe || [], false) +
    '<div class="petit" style="margin-top:8px">' + esc(td('ecart')) + (ca.ecart != null ? ' : <b>' + tdSigne(ca.ecart) + ' Hz</b>' : '') + ' · ' + esc(td('ecart.t')) + '</div>' + tdCourbe(ec, true, 'ec') +
    (ecv.length ? '' : ''));
  // Pictures.
  const im = j.images || [];
  tdPose('td-img', im.length ? im.map(i => {
    const u = 'api/telemesure/ssdv.jpg?cle=' + encodeURIComponent(i.cle) + '&v=' + i.recus, tt = Math.max(1, i.total || 1);
    const bande = (i.bande || []).map(r => '<span' + (r[2] < 0 ? ' class="vide"' : '') + ' style="width:' + (r[1] * 100 / tt).toFixed(3) + '%"></span>').join('');
    return '<div class="td-img"><a href="' + u + '" target="_blank"><img loading="lazy" alt="" src="' + u + '"></a><div>' +
      '<div class="tlm-h"><b>' + esc(td('img.n', i.numero)) + '</b>' + (i.complete ? '<span class="tlm-b ok">' + esc(td('img.complete')) + '</span>' : '<span class="tlm-b encours">' + esc(td('img.partielle')) + '</span>') + '</div>' +
      '<div class="td-bar">' + bande + '</div>' +
      '<div class="petit">' + esc(td('img.paquets', i.recus, (i.estime ? '≈' : '') + i.total, i.pourcent)) + (i.cePassage ? ' · <b>' + esc(td('img.ce', i.cePassage)) + '</b>' : '') +
      (i.manquants && !i.complete ? ' · ' + esc(td('img.manque', i.manquants)) : '') + '</div></div></div>';
  }).join('') : '<div class="petit">' + esc(td('img.vide')) + '</div>');
  // Telemetry decoded.
  const tl = j.tlm || [];
  tdPose('td-tlm', tl.length ? tl.map((x, k) => '<div class="td-tlm"><b>' + hm(x.t, true) + '</b> · ' + esc(x.src) + (x.nom && x.nom !== x.src ? ' · ' + esc(x.nom) : '') +
    (k === 0 ? ' <span class="petit">(' + esc(td('il.y.a', tdSec((now - x.t) / 1000))) + ')</span>' : '') +
    (x.mesures && x.mesures.length && k === 0 ? '<div class="td-m">' + x.mesures.slice(0, 14).map(m => '<span><i>' + esc(m.n) + '</i><b>' + esc(m.v) + '</b></span>').join('') + '</div>' : '') +
    (x.texte ? '<pre class="tlm-pre">' + esc(x.texte.slice(0, k === 0 ? 400 : 120)) + '</pre>' : '') + '</div>').join('') : '<div class="petit">' + esc(td('tlm.vide')) + '</div>');
  // Log.
  tdPose('td-jr', (j.journal || []).length ? j.journal.map(tdLigne).join('') : '<div class="petit">' + esc(td('j.vide')) + '</div>');
}
"""
}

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
 * « Noter dans LogMe »: a small book after each decoded callsign (FT8/FT4, CW, an SSTV picture's FSK id, a spot) that
 * opens, in a new tab, the operator's LogMe entry form already filled (`<log>/?qso&CALL=…`). Shown only when the online
 * log set in SatMe-PC is a LogMe (`E.logme`, from `/api/etat`, see LogMePc). A link: nothing is logged, keyed or sent.
 *
 * `E.logme.champs` is what SatMe knows of the contact now (satellite under its LoTW name, the sky's frequencies, the
 * station's square); each call adds what the decoder read (callsign, square, report, mode). On QO-100 the sky's
 * downlink is the spot's (or the receiver's plus the audio tone), the uplink 8 089,5 MHz lower. The same text runs in
 * the page and under node in LogMeJsTest.
 */
object LogMeJs {

    private val ICONE = IconesPc.svg("menu_book", "lm-ico")

    val CSS = """
  .lm-lien { display:inline-flex; align-items:center; vertical-align:middle; margin-left:3px; padding:0 2px; border-radius:4px; color:var(--texte-3, #8A99A8); opacity:.7; cursor:pointer; text-decoration:none; }
  .lm-lien:hover, .lm-lien:focus-visible { opacity:1; color:var(--rx, #3FE0C8); background:color-mix(in srgb, var(--rx, #3FE0C8) 14%, transparent); }
  .lm-lien .lm-ico { width:13px; height:13px; fill:currentColor; }
"""

    val JS = """
const LM_ICO = '$ICONE';
const LM_QO100_DECALAGE = 8089500000;
function lmEsc(s) { return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&#39;'); }
function lmMhz(hz) { return hz > 0 ? (hz / 1e6).toFixed(6) : ''; }
/** The address of LogMe's entry form filled with [champs] (empty values left out, each cut to 64 characters). */
function lmAdresse(base, champs) {
  if (!base) return '';
  const p = [];
  for (const k of Object.keys(champs || {})) {
    const v = champs[k]; if (v == null) continue;
    const s = String(v).trim().slice(0, 64); if (!s) continue;
    p.push(k.toUpperCase() + '=' + encodeURIComponent(s));
  }
  return base.replace(/\/+${'$'}/, '') + '/?qso' + p.map(x => '&' + x).join('');
}
/** QO-100: the satellite, its mode letters and both sky frequencies from the downlink heard [hzCiel]. */
function lmQo100(hzCiel) {
  const c = { SAT_NAME: 'QO-100', SAT_MODE: 'S/X', PROP_MODE: 'SAT' };
  if (hzCiel > 1e10) { c.FREQ_RX = lmMhz(hzCiel); c.BAND_RX = '3cm'; c.FREQ = lmMhz(hzCiel - LM_QO100_DECALAGE); c.BAND = '13cm'; }
  return c;
}
/** ADIF's mode and submode: FT4 is a submode of MFSK, FT8 a mode of its own. */
function lmMode(m) {
  const u = String(m || '').toUpperCase();
  return u === 'FT4' ? { MODE: 'MFSK', SUBMODE: 'FT4' } : u ? { MODE: u, SUBMODE: null } : {};
}
/** The fields: what SatMe knows now ([ctx]), then [extra] over it (a null value takes a field out). */
function lmChamps(ctx, extra) {
  const c = Object.assign({}, ctx || {});
  for (const k of Object.keys(extra || {})) { if (extra[k] == null || extra[k] === '') delete c[k]; else c[k] = extra[k]; }
  return c;
}
/** On QO-100 now (the cockpit's context), the sky's downlink for an audio tone [hz] (USB), else 0. */
function lmQoCiel(hz) {
  const T = typeof TQ !== 'undefined' ? TQ : null;
  return T && T.contexte && T.contexte.qo100 && T.descente > 1e10 ? T.descente + (hz > 0 && hz < 5000 ? Math.round(hz) : 0) : 0;
}
/**
 * The « Noter dans LogMe » link for [call] (empty unless the log is a LogMe): [extra] the decoder's fields, [dansLien] true
 * inside another link (an SSTV tile), where it is a span that opens the tab itself.
 */
function lmLien(call, extra, dansLien) {
  const L = typeof E !== 'undefined' && E ? E.logme : null;
  const c = String(call || '').trim().toUpperCase();
  if (!L || !L.base || !c || !/[A-Z]/.test(c) || !/[0-9]/.test(c)) return '';
  const u = lmAdresse(L.base, lmChamps(L.champs, Object.assign({ CALL: c }, extra || {})));
  const t = 'Noter ' + c + ' dans LogMe (nouvel onglet, saisie préremplie)';
  return dansLien
    ? '<span class="lm-lien" role="link" tabindex="0" title="' + lmEsc(t) + '" data-u="' + lmEsc(u) + '" onclick="event.preventDefault();event.stopPropagation();window.open(this.dataset.u,\'_blank\',\'noopener\')">' + LM_ICO + '</span>'
    : '<a class="lm-lien" href="' + lmEsc(u) + '" target="_blank" rel="noopener noreferrer" title="' + lmEsc(t) + '" onclick="event.stopPropagation()" ondblclick="event.stopPropagation()">' + LM_ICO + '</a>';
}
/** An FT8/FT4 line [e] ({de, loc, db, hz, mode}) of mode [mode]: square and report as decoded. */
function lmLienFt(e, mode) {
  if (!e || !e.de) return '';
  const qo = lmQoCiel(e.hz);
  return lmLien(e.de, Object.assign(qo ? lmQo100(qo) : {}, lmMode(e.mode || mode || 'FT8'),
    { GRIDSQUARE: e.loc || null, RST_RCVD: e.db != null && e.db !== '' ? (e.db > 0 ? '+' : '') + e.db : null, APP_LOGME_SOURCE: 'satme-ft8' }));
}
/** A CW callsign [call] (decoder or skimmer, its audio tone [hz] when known, its sky frequency [ciel] for a QO-100 spot). */
function lmLienCw(call, hz, ciel) {
  const qo = ciel > 1e10 ? ciel : lmQoCiel(hz);
  return lmLien(call, Object.assign(qo ? lmQo100(qo) : {}, { MODE: 'CW', SUBMODE: null, APP_LOGME_SOURCE: 'satme-cw' }));
}
/** An SSTV picture [i] with its FSK id: its satellite; the sky's frequencies only when it is the one followed now. */
function lmLienSstv(i, dansLien) {
  const q = typeof luQui === 'function' ? luQui(i) : (i && i.idFin) || '';
  if (!i || !q) return '';
  const L = typeof E !== 'undefined' && E ? E.logme : null, suivi = typeof E !== 'undefined' && E && E.suivi ? E.suivi.nom : '';
  const meme = !i.sat || i.sat === suivi;
  const ex = { MODE: 'SSTV', SUBMODE: null, APP_LOGME_SOURCE: 'satme-sstv' };
  if (!meme) Object.assign(ex, { SAT_NAME: /^ISS\b/i.test(i.sat) ? 'ARISS' : i.sat, SAT_MODE: null, FREQ: null, FREQ_RX: null, BAND: null, BAND_RX: null, PROP_MODE: 'SAT' });
  if (/QO-?100/i.test(i.sat || '')) Object.assign(ex, lmQo100(i.hz > 1e10 ? i.hz : 0), i.hz > 1e10 ? {} : { FREQ: null, FREQ_RX: null, BAND: null, BAND_RX: null });
  if (typeof LUS !== 'undefined' && LUS[i.nom] && LUS[i.nom].l) ex.GRIDSQUARE = LUS[i.nom].l[0];
  return L ? lmLien(q, ex, dansLien) : '';
}
/** What changes the links (a list cached on its content redrawn when the log becomes, or stops being, a LogMe). */
function lmCle() { const L = typeof E !== 'undefined' && E ? E.logme : null; return L ? L.base + JSON.stringify(L.champs || {}) : ''; }
"""
}

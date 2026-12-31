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
 * The SSTV reception aid on the page (SSTV tab: each place's waterfall, the light in the side column): the audio waterfall of the sound the decoder hears
 * (the shared [ChuteAudioJs] drawing, 900 to 2600 Hz, about thirteen seconds; one per stream, [sstvChute]), the SSTV tones named on its axis, what the
 * decoder measures drawn over it (the sync tone as it really sits, the gap to 1200 Hz in green / orange / red), one
 * line in plain words saying where reception stands, and the sound level as a small meter.
 *
 * Read only: the page draws what `api/son` already says (`sstvDetail`) and what the waterfall's GET returns; nothing is
 * sent, tuned or transmitted from here. No Kotlin template in the scripts (no dollar sign), no template literals.
 *
 * - [CODE]: pure functions (run by node in SstvSpectreJsTest): `sstvEcartClasse`, `sstvHz`, `sstvVoyant`, `sstvVu`, `sstvRepere`, `sstvIdFin`.
 * - The waterfall's lines: 1200 Hz (sync) a thin plain line, 1500 / 2300 Hz (black / white) dashed, the picture zone barely tinted.
 * - [PAGE]: the DOM side: `sstvCascade(D)` mounts / feeds the waterfall, `sstvVoyantRend(D, S)`.
 * - [STYLE]: the look (tokens of the page).
 */
object SstvSpectreJs {

    /** The SSTV tab's state light and level (the decoder's state, at the top of the side column). */
    const val HTML = """      <div class="sv-voy-l"><span class="sv-voy info" id="sstv-voyant" role="status" aria-live="polite"></span>
        <span class="sv-vu" id="sstv-vu" title="Le niveau du son que le décodeur reçoit : trop faible, bon, saturé"><span class="sv-vu-g"><i class="sv-z1"></i><i class="sv-z2"></i><i class="sv-z3"></i><b id="sstv-vu-i"></b></span><span class="petit" id="sstv-vu-t"></span></span></div>
"""

    /** The main decoder's SSTV waterfall, at the top of its place (as every stream's: [sstvChute]). */
    const val CASC = """      <div class="sx-ch sv-casc" id="sstv-casc" title="Le son du décodeur principal de 900 à 2600 Hz, les dernières secondes : le trait de synchro doit tomber sur 1200 Hz, l’image fait une bande entre 1500 et 2300 Hz"></div>
"""

    const val CODE = """
// ---- SstvSpectreJs.CODE (pure) ----
/** The gap between the sync tone as measured and 1200 Hz: green under 50 Hz, orange under 150, red beyond. */
function sstvEcartClasse(e) { var a = Math.abs(e); return a < 50 ? 'ok' : a < 150 ? 'warn' : 'danger'; }
/** A signed frequency in words: +40 Hz, −612 Hz, 0 Hz. */
function sstvHz(v) { return (v > 0 ? '+' : v < 0 ? '−' : '') + Math.abs(Math.round(v)) + ' Hz'; }
/**
 * The one line of the state. [D] is the decoder's detail (api/son sstvDetail), [c] = { actif (decoding on), mode (name of the picture
 * under way), idFin (the callsign kept beside the last picture) }. Returns { texte, classe: 'ok' | 'warn' | 'danger' | 'info' }.
 * The order is that of what matters most right now: an identifier arriving, a picture under way, the receiver being moved, then how
 * far the sync search has got (the kept identifier rides along, or stands alone when nothing else is heard).
 */
function sstvVoyant(D, c) {
  c = c || {};
  if (!D) return { texte: 'pas de décodeur', classe: 'info' };
  if (c.actif === false) return { texte: 'décodage coupé', classe: 'info' };
  var A = D.afc, ecoute = D.sourceActive !== '' && D.sourceActive != null;
  if (!ecoute) return { texte: 'pas de son', classe: 'warn' };
  if (D.idEnCours) return { texte: 'identifiant de fin en cours…', classe: 'info' };
  if (D.decodage) {
    var m = c.mode || D.force || '', pc = Math.round((D.progres || 0) * 100);
    if (pc < 2) return { texte: 'en-tête ' + (m ? m + ' ' : '') + 'reçu', classe: 'ok' };
    return { texte: 'image en cours ' + pc + ' %' + (m ? ' · ' + m : ''), classe: 'ok' };
  }
  if (A && A.actif && A.applique && A.mesureHz != null && Math.abs(A.mesureHz) >= 20) return { texte: 'l’AFC recale (' + sstvHz(A.totalHz || 0) + ')', classe: 'info' };
  var id = c.idFin ? 'ID de fin : ' + c.idFin : '';
  if (D.ecartSyncHz != null) return { texte: 'synchro trouvée, ' + sstvHz(D.ecartSyncHz) + (id ? ' · ' + id : ''), classe: sstvEcartClasse(D.ecartSyncHz) };
  if (id) return { texte: id, classe: 'ok' };
  if ((D.niveau || 0) >= 0.01) return { texte: 'signal, pas de synchro', classe: 'warn' };
  return { texte: 'rien dans la bande', classe: 'info' };
}
/** The level meter: position 0..1 on a scale from -60 dBFS to 0, and the verdict (too weak under -28 dBFS, saturated over -0.5). */
function sstvVu(niveau) {
  var n = Math.max(0, Math.min(1, niveau || 0));
  var db = n > 0.00003 ? 20 * Math.log(n) / Math.LN10 : -60;
  var pos = Math.max(0, Math.min(1, (db + 60) / 60));
  if (n >= 0.95) return { pos: pos, etat: 'sature', texte: 'saturé', classe: 'danger' };
  if (n < 0.04) return { pos: pos, etat: 'faible', texte: 'trop faible', classe: 'warn' };
  return { pos: pos, etat: 'bon', texte: 'bon', classe: 'ok' };
}
/**
 * The tones named on the axis: { hz, texte, fort, rang, cote, trait } (rang: the row of text, 0 above, 1 below; cote: -1 text left of
 * the line, 1 right, 0 centred; trait: 'plein' the sync line, 'tirets' the black / white bounds, 'tic' a short tick only).
 */
function sstvRepere() {
  return [
    { hz: 1100, texte: '1100', fort: false, rang: 0, cote: -1, trait: 'tic' },
    { hz: 1200, texte: '1200 synchro', fort: true, rang: 1, cote: 0, trait: 'plein' },
    { hz: 1300, texte: '1300', fort: false, rang: 0, cote: 1, trait: 'tic' },
    { hz: 1500, texte: '1500 noir', fort: false, rang: 0, cote: 1, trait: 'tirets' },
    { hz: 1900, texte: '1900 en-tête', fort: true, rang: 0, cote: 1, trait: 'tic' },
    { hz: 2300, texte: '2300 blanc', fort: false, rang: 0, cote: -1, trait: 'tirets' }
  ];
}
/** The picture zone (black to white), tinted. */
var SSTV_IMAGE_HZ = [1500, 2300];
/**
 * The identifier to keep in view. [D]: live detail; [images]: the pictures kept, newest by t; [mem]: the one kept last time.
 * Returns { texte, nom (its picture, '' when heard with none), t, derniere (the newest picture's name when it was taken) }, or null.
 * It stays until a newer picture is kept (without it) or another identifier comes.
 */
function sstvIdFin(D, images, mem) {
  var l = null;
  (images || []).forEach(function (i) { if (i.source !== 'essai' && (!l || (i.t || 0) > (l.t || 0))) l = i; });
  var der = l ? l.nom : '';
  if (D && D.idFin) { var im = (images || []).filter(function (i) { return i.nom === D.idFinImage; })[0]; return { texte: D.idFin, nom: D.idFinImage || '', t: im ? im.t : 0, derniere: der }; }
  if (l && l.idFin) return { texte: l.idFin, nom: l.nom, t: l.t || 0, derniere: der };
  if (mem && mem.derniere === der) return mem;
  return null;
}
"""

    const val PAGE = """
// ---- SstvSpectreJs.PAGE (the DOM) ----
var sstvCasc = null, sstvCascD = null, sstvIdMem = null;
/** The waterfall is dark whatever the theme (its own background): the accents of the dark theme, which read on it in the light one too. */
var SSTV_TEINTES = { texte: '#E8EEF3', mark: '#B07CFF', sync: '#FFD166', ok: '#5BD68A', warn: '#FFB454', danger: '#FF6B6B' };
/** A crisp vertical line at [x] (CSS px) from [y0] to [y1]: plain or dashed, [alpha] its opacity. */
function sstvTrait(co, x, y0, y1, couleur, tirets, alpha) {
  co.save(); co.globalAlpha = alpha == null ? 1 : alpha; co.strokeStyle = couleur; co.lineWidth = 1; co.setLineDash(tirets ? [4, 3] : []);
  co.beginPath(); co.moveTo(Math.round(x) + 0.5, y0); co.lineTo(Math.round(x) + 0.5, y1); co.stroke(); co.restore();
}
/** What the decoder measures, drawn over the waterfall: the picture zone, the named tones, the sync as it sits and its gap. */
function sstvSurcouche(co, geo) { sstvReperes(co, geo, sstvCascD); }
/** The same marks on every stream's waterfall; [D] the decoder's detail when it says where the sync sits (the main one's), else null. */
function sstvReperes(co, geo, D) {
  var W = geo.W, Hh = geo.H, hb = Hh - geo.axe;
  var texte = SSTV_TEINTES.texte, mark = SSTV_TEINTES.mark, sync = SSTV_TEINTES.sync;
  var x1 = geo.x(SSTV_IMAGE_HZ[0]), x2 = geo.x(SSTV_IMAGE_HZ[1]);
  co.save();
  // The picture zone: a very light tint (it must not wash the waterfall out) and a strip along the top edge.
  co.fillStyle = mark; co.globalAlpha = 0.05; co.fillRect(x1, 0, x2 - x1, hb); co.globalAlpha = 0.85; co.fillRect(x1, 0, x2 - x1, 2); co.globalAlpha = 1;
  co.font = '11px sans-serif'; co.textBaseline = 'alphabetic';
  // The lines: sync a thin plain line, black and white dashed, the other tones only a tick at the top and the bottom.
  sstvRepere().forEach(function (m) {
    var x = geo.x(m.hz); if (x < 0) return;
    if (m.trait === 'plein' || m.trait === 'tirets') sstvTrait(co, x, 0, hb, m.trait === 'plein' ? sync : texte, m.trait === 'tirets', m.trait === 'plein' ? 0.95 : 0.8);
    else { co.fillStyle = texte; co.globalAlpha = 0.6; co.fillRect(Math.round(x), 0, 1, 5); co.fillRect(Math.round(x), hb - 5, 1, 5); co.globalAlpha = 1; }
  });
  var e = D && D.ecartSyncHz;
  if (e != null) {
    var cl = sstvEcartClasse(e), col = SSTV_TEINTES[cl];
    var a = geo.x(1200), b = Math.max(2, Math.min(W - 2, geo.x(1200 + e))), y = hb - 16;
    co.fillStyle = col; co.fillRect(Math.round(b) - 1, 0, 3, hb);
    if (Math.abs(b - a) > 8) {
      co.strokeStyle = col; co.lineWidth = 2; co.beginPath(); co.moveTo(a, y); co.lineTo(b, y); co.stroke();
      var s = b > a ? 1 : -1; co.beginPath(); co.moveTo(b, y); co.lineTo(b - 7 * s, y - 4); co.lineTo(b - 7 * s, y + 4); co.closePath(); co.fill();
    }
    var t = sstvHz(e); co.font = 'bold 13px sans-serif'; var w = co.measureText(t).width;
    var tx = Math.max(2, Math.min(W - w - 2, (a + b) / 2 - w / 2));
    co.fillStyle = 'rgba(0,0,0,.8)'; co.fillRect(tx - 3, y - 25, w + 6, 17); co.fillStyle = col; co.fillText(t, tx, y - 12);
  }
  // The names last, over the measured line.
  co.textBaseline = 'alphabetic';
  sstvRepere().forEach(function (m) {
    var x = Math.round(geo.x(m.hz)); if (x < 0) return;
    co.font = (m.fort ? 'bold ' : '') + '11px sans-serif';
    var w = co.measureText(m.texte).width, y = m.rang ? 23 : 11;
    var tx = m.cote < 0 ? x - w - 3 : m.cote > 0 ? x + 3 : x - w / 2;
    tx = Math.max(2, Math.min(W - w - 2, tx));
    co.fillStyle = 'rgba(0,0,0,.78)'; co.fillRect(tx - 2, y - 10, w + 4, 13);
    co.fillStyle = m.hz === 1200 ? sync : texte; co.fillText(m.texte, tx, y);
  });
  co.restore();
}
/**
 * A stream's SSTV waterfall in [el]: 900 to 2600 Hz, about 13 s (64 rows, five a second), the SSTV tones marked, the shared
 * scale; fed by the page ([sxChutes]: api/sstv/chutes), never by the shared poller. [principal]: the sync measured drawn too.
 */
function sstvChute(el, principal) {
  if (!el || typeof caMonte !== 'function') return null;
  return caMonte(el, { mode: 'sstvaccord', bas: 900, haut: 2600, lignes: 64, hauteurCss: '100%', externe: true, compact: true, texte: APT,
    surcouche: principal ? sstvSurcouche : function (co, geo) { sstvReperes(co, geo, null); } });
}
/** Mounts the main decoder's waterfall (once, not on the phone) and gives it what the decoder measures. */
function sstvCascade(D) {
  sstvCascD = D;
  var el = document.getElementById('sstv-casc'); if (!el) return;
  if (window.SATME_TELEPHONE) { el.hidden = true; return; }
  if (!sstvCasc) sstvCasc = sstvChute(el, true);
  if (sstvCasc) sstvCasc.reperes();
}
/** The state line, the level meter. [S]: the page's sound state. */
function sstvVoyantRend(D, S) {
  var v = document.getElementById('sstv-voyant'); if (!v) return;
  var idm = sstvIdMem;
  var r = sstvVoyant(D, { actif: !!(S && S.sstv), mode: S && S.sstvMode, idFin: idm ? idm.texte : '' });
  if (v.textContent !== r.texte) v.textContent = r.texte;
  var cl = 'sv-voy ' + r.classe; if (v.className !== cl) v.className = cl;
  var u = sstvVu(D ? D.niveau : 0), i = document.getElementById('sstv-vu-i'), t = document.getElementById('sstv-vu-t');
  i.style.left = Math.round(u.pos * 100) + '%';
  var tt = D && D.sourceActive ? u.texte : ''; if (t.textContent !== tt) t.textContent = tt;
  t.className = 'petit sv-' + (tt ? u.classe : 'info');
  document.getElementById('sstv-vu').classList.toggle('sv-vide', !tt);
}
"""

    const val STYLE = """
  /* ---------------------------------------------------------------- the SSTV reception aid (SstvSpectreJs) */
  .sv-voy-l { display:flex; align-items:center; gap:10px; margin-top:6px; min-height:24px; flex-wrap:wrap; }
  .sv-voy { flex:1; min-width:180px; font-weight:600; font-size:14px; padding:2px 10px; border-radius:var(--r2); background:var(--s3); color:var(--texte); border-left:4px solid var(--info); }
  .sv-voy.ok { border-left-color:var(--ok); background:color-mix(in srgb, var(--ok) 14%, var(--s3)); }
  .sv-voy.warn { border-left-color:var(--warn); background:color-mix(in srgb, var(--warn) 14%, var(--s3)); }
  .sv-voy.danger { border-left-color:var(--danger); background:color-mix(in srgb, var(--danger) 14%, var(--s3)); }
  .sv-vu { display:inline-flex; align-items:center; gap:6px; }
  .sv-vu.sv-vide { opacity:.45; }
  .sv-vu-g { position:relative; display:inline-flex; width:96px; height:8px; border-radius:4px; overflow:hidden; background:var(--creux); }
  .sv-vu-g i { display:block; height:100%; opacity:.55; }
  .sv-z1 { width:53%; background:var(--warn); } .sv-z2 { width:46%; background:var(--ok); } .sv-z3 { width:1%; background:var(--danger); }
  .sv-vu-g b { position:absolute; top:-1px; bottom:-1px; width:3px; margin-left:-1px; background:var(--texte); border-radius:1px; left:0; }
  .sv-vu .petit { min-width:62px; font-weight:600; }
  .sv-vu .sv-ok { color:var(--ok); } .sv-vu .sv-warn { color:var(--warn); } .sv-vu .sv-danger { color:var(--danger); }
  .sv-casc.ca { margin:6px 0 2px; }
  .sx-idfin { margin-top:6px; padding:4px 10px; border-radius:var(--r2); background:color-mix(in srgb, var(--ok) 14%, var(--s3)); border-left:4px solid var(--ok); font-size:15px; }
  .sx-idfin[hidden] { display:none; }
  .sx-idfin b { font-size:20px; letter-spacing:1px; }
  .sx-idfin button { margin:0 0 0 6px; }
"""
}
